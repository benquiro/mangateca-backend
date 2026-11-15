package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.application.auth.RefreshTokenCleanupService;
import com.mangateca.api.identity.scheduling.RefreshTokenCleanupJob;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "mangateca.observability.metrics.password=" + RefreshTokenCleanupIT.COLLECTOR_SECRET)
@AutoConfigureMetrics
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, OrderTestClockConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RefreshTokenCleanupIT {

    static final String COLLECTOR_SECRET = "refresh-cleanup-collector";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired private RefreshTokenCleanupService cleanupService;
    @Autowired private JdbcClient jdbc;
    @Autowired private MutableClock mutableClock;
    @Autowired private MeterRegistry meterRegistry;
    @Autowired private RestTestClient restClient;
    @Autowired private ApplicationContext context;

    @BeforeEach
    void setUp() {
        this.mutableClock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        this.jdbc.sql("DELETE FROM refresh_tokens").update();
        this.jdbc.sql("DELETE FROM users").update();
    }

    @Test
    @Order(1)
    @DisplayName("FR-011 / SC-005: el contador se registra en 0.0 en /actuator/prometheus y el job no se registra en test")
    void exposesCounterInitializedAtZeroAndDisablesJobInTestProfile() {
        assertThat(this.context.getEnvironment().getProperty("mangateca.identity.refresh-tokens.cleanup-enabled"))
                .isEqualTo("false");
        assertThat(this.context.getBeanNamesForType(RefreshTokenCleanupJob.class)).isEmpty();

        EntityExchangeResult<String> scrape =
                this.restClient
                        .get()
                        .uri("/actuator/prometheus")
                        .headers(headers -> headers.setBasicAuth("metrics", COLLECTOR_SECRET))
                        .exchange()
                        .returnResult(String.class);

        assertThat(scrape.getStatus().value()).isEqualTo(200);
        assertThat(scrape.getResponseBody())
                .contains("mangateca_identity_refresh_tokens_cleaned_total 0.0");
    }

    @Test
    @Order(2)
    @DisplayName("US3-1 / FR-008 / FR-009: purga solo expires_at < cutoff y desvincula cadenas replaced_by sin error de FK")
    void purgesExpiredTokensAndUnlinksReplacedByChains() {
        UUID userId = insertUser("cleanup-" + UUID.randomUUID() + "@example.com");
        Instant now = this.mutableClock.instant();
        Instant cutoff = now.minus(Duration.ofDays(7));
        UUID familyId = UUID.randomUUID();

        UUID oldActive = insertToken(userId, familyId, cutoff.minusSeconds(1), null, null);
        UUID oldRotated = insertToken(userId, familyId, cutoff.minusSeconds(60), now.minus(Duration.ofDays(8)), null);
        UUID recentPointingToOld =
                insertToken(userId, familyId, cutoff.plusSeconds(60), now.minus(Duration.ofDays(1)), oldActive);
        UUID oldPointingToRecent =
                insertToken(userId, familyId, cutoff.minusSeconds(30), now.minus(Duration.ofDays(8)), recentPointingToOld);
        UUID exactBoundary = insertToken(userId, familyId, cutoff, now.minus(Duration.ofDays(1)), null);
        UUID activeValid = insertToken(userId, familyId, now.plus(Duration.ofDays(5)), null, null);

        double before = counterValue();

        int deleted = this.cleanupService.purgeExpired();

        assertThat(deleted).isEqualTo(3);
        assertThat(counterValue() - before).isEqualTo(3.0);

        List<UUID> remainingIds = this.jdbc.sql("SELECT id FROM refresh_tokens").query(UUID.class).list();
        assertThat(remainingIds)
                .containsExactlyInAnyOrder(recentPointingToOld, exactBoundary, activeValid)
                .doesNotContain(oldActive, oldRotated, oldPointingToRecent);

        UUID survivingReplacedBy =
                this.jdbc
                        .sql("SELECT replaced_by FROM refresh_tokens WHERE id = :id")
                        .param("id", recentPointingToOld)
                        .query(UUID.class)
                        .optional()
                        .orElse(null);
        assertThat(survivingReplacedBy).isNull();
    }

    @Test
    @Order(3)
    @DisplayName("US3-2 / FR-008: token rotado dentro de retencion sobrevive a la purga y sigue disparando deteccion de robo")
    void preservesRecentRotatedTokenForTheftDetection() {
        String email = "theft-" + UUID.randomUUID() + "@example.com";
        register(email, "S3cret-pass-123");
        String cookie1 = loginRefreshCookie(email, "S3cret-pass-123");

        EntityExchangeResult<String> rotated =
                this.restClient
                        .post()
                        .uri("/api/v1/auth/refresh")
                        .header("Cookie", "refresh_token=" + cookie1)
                        .exchange()
                        .returnResult(String.class);
        assertThat(rotated.getStatus().value()).isEqualTo(200);
        String cookie2 = extractRefreshCookie(rotated);

        int deleted = this.cleanupService.purgeExpired();
        assertThat(deleted).isZero();

        this.mutableClock.set(this.mutableClock.instant().plusSeconds(16));

        EntityExchangeResult<String> replay =
                this.restClient
                        .post()
                        .uri("/api/v1/auth/refresh")
                        .header("Cookie", "refresh_token=" + cookie1)
                        .exchange()
                        .returnResult(String.class);
        assertThat(replay.getStatus().value()).isEqualTo(401);

        EntityExchangeResult<String> victimAttempt =
                this.restClient
                        .post()
                        .uri("/api/v1/auth/refresh")
                        .header("Cookie", "refresh_token=" + cookie2)
                        .exchange()
                        .returnResult(String.class);
        assertThat(victimAttempt.getStatus().value()).isEqualTo(401);
    }

    @Test
    @Order(4)
    @DisplayName("US3-4 / SC-005: el job emite log INFO estructurado con requestId, conteo y retencion sin PII ni tokens")
    void logsStructuredSummaryWithRequestIdAndNoPii(CapturedOutput output) {
        String email = "privacy-rt-" + UUID.randomUUID() + "@example.com";
        UUID userId = insertUser(email);
        Instant cutoff = this.mutableClock.instant().minus(Duration.ofDays(7));
        insertToken(userId, UUID.randomUUID(), cutoff.minusSeconds(10), null, null);

        RefreshTokenCleanupJob job = new RefreshTokenCleanupJob(this.cleanupService);
        int mark = output.getAll().length();
        job.run();
        String newLogs = output.getAll().substring(mark);

        List<JsonNode> cleanupLogs =
                newLogs.lines()
                        .filter(line -> line.contains("Limpieza de tokens de renovación expirados terminada"))
                        .map(MAPPER::readTree)
                        .toList();

        assertThat(cleanupLogs).hasSize(1);
        JsonNode entry = cleanupLogs.getFirst();
        assertThat(entry.path("log").path("level").asString()).isEqualTo("INFO");
        assertThat(entry.path("requestId").asString()).isNotBlank();
        assertThat(entry.path("message").asString())
                .contains("eliminados=1")
                .contains("retención=" + Duration.ofDays(7));
        assertThat(newLogs).doesNotContain(userId.toString()).doesNotContain(email);
    }

    @Test
    @Order(5)
    @DisplayName("H24: purga más de 1000 refresh tokens expirados en múltiples lotes preservando vigentes")
    void purgesMoreThanOneThousandExpiredTokensAcrossBatches() {
        UUID userId = insertUser("batch-rt-" + UUID.randomUUID() + "@example.com");
        Instant now = this.mutableClock.instant();
        Instant expiredAt = now.minus(Duration.ofDays(8));
        UUID familyId = UUID.randomUUID();
        UUID prev = null;
        for (int i = 0; i < 1250; i++) {
            prev = insertToken(userId, familyId, expiredAt.minusSeconds(i), expiredAt.minusSeconds(i + 1), prev);
        }
        UUID activeId = insertToken(userId, familyId, now.plus(Duration.ofDays(5)), null, prev);
        double before = counterValue();

        int deleted = this.cleanupService.purgeExpired();

        assertThat(deleted).isEqualTo(1250);
        assertThat(counterValue() - before).isEqualTo(1250.0);
        List<UUID> remaining = this.jdbc.sql("SELECT id FROM refresh_tokens WHERE user_id = :u")
                .param("u", userId)
                .query(UUID.class)
                .list();
        assertThat(remaining).containsExactly(activeId);
    }

    private double counterValue() {
        return this.meterRegistry.get("mangateca.identity.refresh.tokens.cleaned").counter().count();
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        Instant now = this.mutableClock.instant();
        this.jdbc
                .sql("""
                        INSERT INTO users (id, email, display_name, password_hash, role, enabled, failed_login_attempts, created_at, updated_at)
                        VALUES (:id, :email, 'Usuario Test', 'hash', 'CUSTOMER', true, 0, :now, :now)
                        """)
                .param("id", id)
                .param("email", email)
                .param("now", Timestamp.from(now))
                .update();
        return id;
    }

    private UUID insertToken(
            UUID userId, UUID familyId, Instant expiresAt, Instant revokedAt, UUID replacedBy) {
        UUID id = UUID.randomUUID();
        this.jdbc
                .sql("""
                        INSERT INTO refresh_tokens (id, user_id, token_hash, family_id, expires_at, revoked_at, replaced_by, created_at)
                        VALUES (:id, :userId, :hash, :familyId, :expiresAt, :revokedAt, :replacedBy, :createdAt)
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("hash", sha256(id.toString()))
                .param("familyId", familyId)
                .param("expiresAt", Timestamp.from(expiresAt))
                .param("revokedAt", revokedAt != null ? Timestamp.from(revokedAt) : null)
                .param("replacedBy", replacedBy)
                .param("createdAt", Timestamp.from(this.mutableClock.instant().minus(Duration.ofDays(15))))
                .update();
        return id;
    }

    private void register(String email, String password) {
        EntityExchangeResult<String> result =
                this.restClient
                        .post()
                        .uri("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"email\":\"" + email + "\",\"displayName\":\"Test\",\"password\":\"" + password + "\"}")
                        .exchange()
                        .returnResult(String.class);
        assertThat(result.getStatus().value()).isEqualTo(201);
    }

    private String loginRefreshCookie(String email, String password) {
        EntityExchangeResult<String> result =
                this.restClient
                        .post()
                        .uri("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
                        .exchange()
                        .returnResult(String.class);
        assertThat(result.getStatus().value()).isEqualTo(200);
        return extractRefreshCookie(result);
    }

    private static String extractRefreshCookie(EntityExchangeResult<String> result) {
        return result.getResponseCookies().getFirst("refresh_token").getValue();
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

package com.mangateca.api.cart;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.application.AbandonedCartCleanupService;
import com.mangateca.api.cart.scheduling.AbandonedCartCleanupJob;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "mangateca.observability.metrics.password=" + AbandonedCartCleanupIT.COLLECTOR_SECRET)
@AutoConfigureMetrics
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, OrderTestClockConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AbandonedCartCleanupIT {

    static final String COLLECTOR_SECRET = "cart-cleanup-collector";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired private AbandonedCartCleanupService cleanupService;
    @Autowired private JdbcClient jdbc;
    @Autowired private MutableClock mutableClock;
    @Autowired private MeterRegistry meterRegistry;
    @Autowired private RestTestClient restClient;
    @Autowired private ApplicationContext context;

    private CartTestData carts;
    private CatalogTestData catalog;
    private InventoryTestData inventory;

    @BeforeEach
    void setUp() {
        this.mutableClock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        this.carts = new CartTestData(this.jdbc);
        this.catalog = new CatalogTestData(this.jdbc);
        this.inventory = new InventoryTestData(this.jdbc);
        this.carts.clear();
        this.catalog.clear();
    }

    @Test
    @Order(1)
    @DisplayName("FR-011 / SC-005: el contador se registra en 0.0 en /actuator/prometheus y el job no se registra en test")
    void exposesCounterInitializedAtZeroAndDisablesJobInTestProfile() {
        assertThat(this.context.getEnvironment().getProperty("mangateca.cart.cleanup.enabled")).isEqualTo("false");
        assertThat(this.context.getBeanNamesForType(AbandonedCartCleanupJob.class)).isEmpty();

        EntityExchangeResult<String> scrape =
                this.restClient
                        .get()
                        .uri("/actuator/prometheus")
                        .headers(headers -> headers.setBasicAuth("metrics", COLLECTOR_SECRET))
                        .exchange()
                        .returnResult(String.class);

        assertThat(scrape.getStatus().value()).isEqualTo(200);
        assertThat(scrape.getResponseBody())
                .contains("mangateca_cart_abandoned_carts_cleaned_total 0.0");
    }

    @Test
    @Order(2)
    @DisplayName("US3-3 / FR-010 / SC-004: purga carritos inactivos (con lineas y vacios) en cascada y preserva vigentes y semilla")
    void purgesAbandonedCartsWithAndWithoutItemsAndPreservesRecentOnes() {
        UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "Manga Cart", 1200, 10);
        Instant now = this.mutableClock.instant();
        Instant cutoff = now.minus(Duration.ofDays(30));

        UUID abandonedWithItemsCustomer = UUID.randomUUID();
        UUID abandonedWithItemsCart = insertCartAt(abandonedWithItemsCustomer, cutoff.minusSeconds(1));
        this.carts.line(abandonedWithItemsCart, product, 2, 1);

        UUID abandonedEmptyCustomer = UUID.randomUUID();
        insertCartAt(abandonedEmptyCustomer, cutoff.minus(Duration.ofDays(5)));

        UUID exactBoundaryCustomer = UUID.randomUUID();
        UUID exactBoundaryCart = insertCartAt(exactBoundaryCustomer, cutoff);
        this.carts.line(exactBoundaryCart, product, 1, 1);

        UUID seed13dCustomer = UUID.randomUUID();
        UUID seed13dCart = insertCartAt(seed13dCustomer, now.minus(Duration.ofDays(13)));
        this.carts.line(seed13dCart, product, 1, 1);

        UUID seed10dCustomer = UUID.randomUUID();
        insertCartAt(seed10dCustomer, now.minus(Duration.ofDays(10)));

        UUID seed3dCustomer = UUID.randomUUID();
        insertCartAt(seed3dCustomer, now.minus(Duration.ofDays(3)));

        double before = counterValue();

        int deleted = this.cleanupService.purgeAbandoned();

        assertThat(deleted).isEqualTo(2);
        assertThat(counterValue() - before).isEqualTo(2.0);
        assertThat(this.carts.hasCart(abandonedWithItemsCustomer)).isFalse();
        assertThat(this.carts.hasCart(abandonedEmptyCustomer)).isFalse();
        assertThat(this.carts.lines(abandonedWithItemsCustomer)).isEmpty();

        assertThat(this.carts.hasCart(exactBoundaryCustomer)).isTrue();
        assertThat(this.carts.lines(exactBoundaryCustomer)).hasSize(1);
        assertThat(this.carts.hasCart(seed13dCustomer)).isTrue();
        assertThat(this.carts.hasCart(seed10dCustomer)).isTrue();
        assertThat(this.carts.hasCart(seed3dCustomer)).isTrue();
    }

    @Test
    @Order(3)
    @DisplayName("US3-4 / SC-005: el job emite log INFO estructurado con requestId, conteo y retencion sin customerId ni PII")
    void logsStructuredSummaryWithRequestIdAndNoPii(CapturedOutput output) {
        UUID customerId = UUID.randomUUID();
        Instant cutoff = this.mutableClock.instant().minus(Duration.ofDays(30));
        insertCartAt(customerId, cutoff.minusSeconds(60));

        AbandonedCartCleanupJob job = new AbandonedCartCleanupJob(this.cleanupService);
        int mark = output.getAll().length();
        job.run();
        String newLogs = output.getAll().substring(mark);

        List<JsonNode> cleanupLogs =
                newLogs.lines()
                        .filter(line -> line.contains("Limpieza de carritos inactivos terminada"))
                        .map(MAPPER::readTree)
                        .toList();

        assertThat(cleanupLogs).hasSize(1);
        JsonNode entry = cleanupLogs.getFirst();
        assertThat(entry.path("log").path("level").asString()).isEqualTo("INFO");
        assertThat(entry.path("requestId").asString()).isNotBlank();
        assertThat(entry.path("message").asString())
                .contains("eliminados=1")
                .contains("retención=" + Duration.ofDays(30));
        assertThat(newLogs).doesNotContain(customerId.toString());
    }

    @Test
    @Order(4)
    @DisplayName("H24: purga más de 1000 carritos inactivos en múltiples lotes sin perder carritos vigentes")
    void purgesMoreThanOneThousandAbandonedCartsAcrossBatches() {
        Instant now = this.mutableClock.instant();
        Instant staleTs = now.minus(Duration.ofDays(31));
        for (int i = 0; i < 1250; i++) {
            insertCartAt(UUID.randomUUID(), staleTs.minusSeconds(i));
        }
        UUID activeCustomer = UUID.randomUUID();
        insertCartAt(activeCustomer, now.minus(Duration.ofDays(1)));
        double before = counterValue();

        int deleted = this.cleanupService.purgeAbandoned();

        assertThat(deleted).isEqualTo(1250);
        assertThat(counterValue() - before).isEqualTo(1250.0);
        assertThat(this.carts.hasCart(activeCustomer)).isTrue();
    }

    @Test
    @Order(5)
    @DisplayName("034 US7 / FR-019: purga carritos de invitado con 30 días o más sin escrituras y conserva los de 29; la regla de clientes no cambia")
    void purgesExpiredGuestCartsAndKeepsRecentOnesWithoutChangingTheCustomerRule() {
        UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "Manga Invitado", 1200, 10);
        Instant now = this.mutableClock.instant();

        String expiredHash = "e".repeat(64);
        UUID expiredCart = this.carts.guestCart(expiredHash, now.minus(Duration.ofDays(31)));
        this.carts.line(expiredCart, product, 2, 1);
        String boundaryHash = "b".repeat(64);
        this.carts.guestCart(boundaryHash, now.minus(Duration.ofDays(30)));
        String recentHash = "a".repeat(64);
        UUID recentCart = this.carts.guestCart(recentHash, now.minus(Duration.ofDays(29)));
        this.carts.line(recentCart, product, 1, 1);
        // Cada regla toca solo lo suyo: un carrito de cliente reciente y un invitado con updated_at antiguo pero
        // actividad reciente (la regla de invitados mira last_activity_at, no updated_at).
        UUID customer = UUID.randomUUID();
        insertCartAt(customer, now.minus(Duration.ofDays(3)));
        String staleUpdateHash = "d".repeat(64);
        this.carts.guestCart(staleUpdateHash, now.minus(Duration.ofDays(2)));
        this.jdbc.sql("UPDATE carts SET updated_at = :ts WHERE guest_token_hash = :hash")
                .param("ts", Timestamp.from(now.minus(Duration.ofDays(90))))
                .param("hash", staleUpdateHash)
                .update();
        double before = counterValue();

        int deleted = this.cleanupService.purgeAbandoned();

        assertThat(deleted).isEqualTo(2);
        assertThat(counterValue() - before).isEqualTo(2.0);
        assertThat(this.carts.hasGuestCart(expiredHash)).isFalse();
        assertThat(this.carts.hasGuestCart(boundaryHash)).isFalse();
        assertThat(this.carts.hasGuestCart(recentHash)).isTrue();
        assertThat(this.carts.hasGuestCart(staleUpdateHash)).isTrue();
        assertThat(this.carts.hasCart(customer)).isTrue();
        assertThat(this.jdbc.sql("SELECT count(*) FROM cart_items WHERE cart_id = :id")
                        .param("id", expiredCart)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    private double counterValue() {
        return this.meterRegistry.get("mangateca.cart.abandoned.carts.cleaned").counter().count();
    }

    private UUID insertCartAt(UUID customerId, Instant updatedAt) {
        UUID cartId = this.carts.cart(customerId);
        this.jdbc
                .sql("UPDATE carts SET created_at = :ts, updated_at = :ts WHERE id = :id")
                .param("ts", Timestamp.from(updatedAt))
                .param("id", cartId)
                .update();
        return cartId;
    }
}

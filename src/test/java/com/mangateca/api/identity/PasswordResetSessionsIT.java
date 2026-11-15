package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import com.mangateca.api.mail.support.RecordingMailSender;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/** 012 US3: el restablecimiento cierra todas las sesiones y el cambio desde el perfil invalida el token. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({
  TestcontainersConfiguration.class,
  TestSecurityConfiguration.class,
  OrderTestClockConfiguration.class
})
class PasswordResetSessionsIT {

  private static final String ME = "/api/v1/users/me";
  private static final String NEW_PASSWORD = "Nueva-clave-2026";
  private static final Pattern LINK = Pattern.compile("/reset-password#token=([A-Za-z0-9_-]+)");

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private RecordingMailSender mailSender;
  @Autowired private MutableClock clock;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    clock.set(Instant.now());
    mailSender.clear();
  }

  @Test
  @DisplayName("US3-1 / FR-015 / SC-005: tras restablecer, ninguna cookie de renovación sigue vigente")
  void shouldRevokeEveryRefreshSession() {
    Session first = identity.registerAndLogin();
    Session second = identity.session(first.userId(), first.email(), first.password());
    String token = requestToken(first.email());

    assertThat(reset(token).getStatus().value()).isEqualTo(204);

    assertThat(identity.refresh(first.refreshCookie()).getStatus().value()).isEqualTo(401);
    assertThat(identity.refresh(second.refreshCookie()).getStatus().value()).isEqualTo(401);
  }

  @Test
  @DisplayName("US3-2 / FR-016: el token de acceso emitido antes del restablecimiento recibe 401")
  void shouldRejectPreviouslyIssuedAccessTokens() {
    Session session = identity.registerAndLogin();
    assertThat(me(session.accessToken()).getStatus().value()).isEqualTo(200);
    String token = requestToken(session.email());

    assertThat(reset(token).getStatus().value()).isEqualTo(204);

    assertThat(me(session.accessToken()).getStatus().value()).isEqualTo(401);
  }

  @Test
  @DisplayName("US3-3: tras restablecer, un inicio de sesión nuevo abre una sesión que renueva y accede")
  void shouldAllowAFreshSessionAfterReset() {
    Session session = identity.registerAndLogin();
    String token = requestToken(session.email());
    assertThat(reset(token).getStatus().value()).isEqualTo(204);

    Session fresh = identity.session(session.userId(), session.email(), NEW_PASSWORD);

    assertThat(me(fresh.accessToken()).getStatus().value()).isEqualTo(200);
    assertThat(identity.refresh(fresh.refreshCookie()).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("US3-4 / FR-017: cambiar la contraseña desde el perfil invalida el token vigente y no envía aviso")
  void shouldInvalidateTheRecoveryTokenWhenThePasswordChangesFromTheProfile() {
    Session session = identity.registerAndLogin();
    String token = requestToken(session.email());
    mailSender.clear();

    EntityExchangeResult<String> change =
        client
            .put()
            .uri(ME + "/password")
            .header("Authorization", "Bearer " + session.accessToken())
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                "{\"currentPassword\":\"" + session.password() + "\",\"newPassword\":\""
                    + NEW_PASSWORD + "\"}")
            .exchange()
            .returnResult(String.class);

    assertThat(change.getStatus().value()).isEqualTo(200);
    assertThat(change.getResponseBody()).contains("access_token");
    EntityExchangeResult<String> reset = reset(token);
    assertThat(reset.getStatus().value()).isEqualTo(400);
    assertThat(reset.getResponseBody()).contains("urn:mangateca:problem:invalid-recovery-token");
    Awaitility.await()
        .during(Duration.ofMillis(400))
        .atMost(Duration.ofSeconds(5))
        .until(() -> mailSender.messages().isEmpty());
  }

  private String requestToken(String email) {
    EntityExchangeResult<String> requested =
        client
            .post()
            .uri("/api/v1/auth/password-recovery-requests")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"email\":\"" + email + "\"}")
            .exchange()
            .returnResult(String.class);
    assertThat(requested.getStatus().value()).isEqualTo(202);
    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> !mailSender.messagesTo(email).isEmpty());
    List<MimeMessage> mails = mailSender.messagesTo(email);
    Matcher matcher = LINK.matcher(RecordingMailSender.text(mails.getFirst()));
    assertThat(matcher.find()).isTrue();
    mailSender.clear();
    return matcher.group(1);
  }

  private EntityExchangeResult<String> reset(String token) {
    return client
        .post()
        .uri("/api/v1/auth/password-resets")
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"token\":\"" + token + "\",\"newPassword\":\"" + NEW_PASSWORD + "\"}")
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> me(String accessToken) {
    return client
        .get()
        .uri(ME)
        .header("Authorization", "Bearer " + accessToken)
        .exchange()
        .returnResult(String.class);
  }
}

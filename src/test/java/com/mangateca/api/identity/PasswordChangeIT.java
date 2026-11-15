package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class PasswordChangeIT {

  private static final String PASSWORD = "/api/v1/users/me/password";
  private static final String NEW_PASSWORD = "Nueva-secreta-22";
  private static final String WRONG_PASSWORD = "Incorrecta-999";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
  }

  @Test
  @DisplayName("Escenario 1 / SC-005: tras el cambio valido solo la nueva contrasena inicia sesion")
  void shouldLoginOnlyWithNewPassword() {
    Session session = identity.registerAndLogin();

    EntityExchangeResult<String> result =
        change(session.accessToken(), session.password(), NEW_PASSWORD);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("access_token").asString()).isNotBlank();
    assertThat(identity.login(session.email(), NEW_PASSWORD).getStatus().value()).isEqualTo(200);
    assertThat(identity.login(session.email(), session.password()).getStatus().value())
        .isEqualTo(401);
  }

  @Test
  @DisplayName(
      "Escenario 2 / FR-016: contrasena actual incorrecta responde 400, no cambia el hash y suma un fallo")
  void shouldRejectWrongCurrentPassword() {
    Session session = identity.registerAndLogin();
    String hashBefore = hash(session.userId());
    int attemptsBefore = failedAttempts(session.userId());

    EntityExchangeResult<String> result =
        change(session.accessToken(), WRONG_PASSWORD, NEW_PASSWORD);

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(type(result)).isEqualTo("urn:mangateca:problem:invalid-current-password");
    assertThat(hash(session.userId())).isEqualTo(hashBefore);
    assertThat(failedAttempts(session.userId())).isEqualTo(attemptsBefore + 1);
  }

  @Test
  @DisplayName("Escenario 3 / FR-017: nueva contrasena de 7 caracteres responde 400 y no cambia el hash")
  void shouldRejectNewPasswordOutsidePolicy() {
    Session session = identity.registerAndLogin();
    String hashBefore = hash(session.userId());

    EntityExchangeResult<String> result =
        change(session.accessToken(), session.password(), "a".repeat(7));

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(errorFields(result)).containsOnly("newPassword");
    assertThat(hash(session.userId())).isEqualTo(hashBefore);
  }

  @Test
  @DisplayName(
      "Escenario 4 / FR-017: nueva igual a la actual responde 400 same-password y no cambia el hash")
  void shouldRejectSamePassword() {
    Session session = identity.registerAndLogin();
    String hashBefore = hash(session.userId());

    EntityExchangeResult<String> result =
        change(session.accessToken(), session.password(), session.password());

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(type(result)).isEqualTo("urn:mangateca:problem:same-password");
    assertThat(errorFields(result)).containsExactly("newPassword");
    assertThat(hash(session.userId())).isEqualTo(hashBefore);
  }

  @Test
  @DisplayName(
      "Escenario 5 / FR-018 / SC-005: el cambio revoca todas las sesiones de renovacion, incluida la actual")
  void shouldRevokeAllRefreshSessions() {
    Session first = identity.registerAndLogin();
    Session second = identity.session(first.userId(), first.email(), first.password());

    EntityExchangeResult<String> result =
        change(first.accessToken(), first.password(), NEW_PASSWORD);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(identity.refresh(first.refreshCookie()).getStatus().value()).isEqualTo(401);
    assertThat(identity.refresh(second.refreshCookie()).getStatus().value()).isEqualTo(401);
    List<Boolean> revoked =
        jdbc.queryForList(
            "select revoked_at is not null from refresh_tokens where user_id = ?",
            Boolean.class,
            first.userId());
    assertThat(revoked).hasSizeGreaterThanOrEqualTo(2).containsOnly(true);
  }

  @Test
  @DisplayName(
      "Escenario 6 / Edge Cases: tras 5 fallos la cuenta se bloquea sin evaluar la contrasena, igual que el login")
  void shouldLockAccountAfterFiveFailures() {
    Session session = identity.registerAndLogin();
    for (int i = 0; i < 5; i++) {
      assertThat(change(session.accessToken(), WRONG_PASSWORD, NEW_PASSWORD).getStatus().value())
          .isEqualTo(400);
    }
    String hashBefore = hash(session.userId());

    EntityExchangeResult<String> locked =
        change(session.accessToken(), session.password(), NEW_PASSWORD);

    assertThat(locked.getStatus().value()).isEqualTo(429);
    assertThat(type(locked)).isEqualTo("urn:mangateca:problem:account-locked");
    String retryAfter = locked.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
    assertThat(retryAfter).isNotNull();
    assertThat(Long.parseLong(retryAfter)).isPositive();
    assertThat(hash(session.userId())).isEqualTo(hashBefore);
    EntityExchangeResult<String> login = identity.login(session.email(), session.password());
    assertThat(login.getStatus().value()).isEqualTo(401);
    assertThat(type(login)).isEqualTo("urn:mangateca:problem:invalid-credentials");
  }

  @Test
  @DisplayName("FR-016: un cambio valido tras 2 fallos reinicia el contador de intentos fallidos")
  void shouldResetFailedAttemptsAfterSuccessfulChange() {
    Session session = identity.registerAndLogin();
    change(session.accessToken(), WRONG_PASSWORD, NEW_PASSWORD);
    change(session.accessToken(), WRONG_PASSWORD, NEW_PASSWORD);
    assertThat(failedAttempts(session.userId())).isEqualTo(2);

    EntityExchangeResult<String> result =
        change(session.accessToken(), session.password(), NEW_PASSWORD);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(failedAttempts(session.userId())).isZero();
  }

  private EntityExchangeResult<String> change(String token, String current, String next) {
    return client
        .put()
        .uri(PASSWORD)
        .header("Authorization", "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}")
        .exchange()
        .returnResult(String.class);
  }

  private String hash(UUID userId) {
    return jdbc.queryForObject("select password_hash from users where id = ?", String.class, userId);
  }

  private int failedAttempts(UUID userId) {
    Integer attempts =
        jdbc.queryForObject(
            "select failed_login_attempts from users where id = ?", Integer.class, userId);
    assertThat(attempts).isNotNull();
    return attempts;
  }

  private static String type(EntityExchangeResult<String> result) {
    return MAPPER.readTree(result.getResponseBody()).path("type").asString();
  }

  private static List<String> errorFields(EntityExchangeResult<String> result) {
    List<String> fields = new ArrayList<>();
    MAPPER
        .readTree(result.getResponseBody())
        .path("errors")
        .forEach(e -> fields.add(e.path("field").asString()));
    return fields;
  }
}

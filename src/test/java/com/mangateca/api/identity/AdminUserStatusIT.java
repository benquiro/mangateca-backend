package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.ProblemDetailsAssertions;
import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.AdminEventRecorder;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({
  TestcontainersConfiguration.class,
  TestSecurityConfiguration.class,
  AdminEventRecorder.class
})
class AdminUserStatusIT {

  private static final String USERS = "/api/v1/admin/users/";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private AdminEventRecorder events;

  private IdentityTestClient identity;
  private Session admin;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    admin = identity.registerAdminAndLogin();
  }

  @Test
  @DisplayName("US2-1 / FR-007: bloquear responde BLOCKED y el login con la clave correcta falla como uno invalido")
  void shouldBlockAccountAndRejectItsLogin() {
    Session customer = identity.registerAndLogin();

    EntityExchangeResult<String> result = putStatus(customer.userId(), "BLOCKED", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("status").asString())
        .isEqualTo("BLOCKED");
    EntityExchangeResult<String> blocked = identity.login(customer.email(), customer.password());
    EntityExchangeResult<String> wrongPassword = identity.login(customer.email(), "wrong-" + customer.password());
    assertThat(blocked.getStatus().value()).isEqualTo(401);
    assertThat(blocked.getStatus()).isEqualTo(wrongPassword.getStatus());
    assertThat(ProblemDetailsAssertions.withoutRequestId(blocked.getResponseBody()))
        .isEqualTo(ProblemDetailsAssertions.withoutRequestId(wrongPassword.getResponseBody()));
  }

  @Test
  @DisplayName("US2-2 / FR-008 / FR-016: bloquear revoca las sesiones de renovacion y el token de acceso vigente")
  void shouldRevokeSessionsAndAccessTokensOnBlock() {
    Session first = identity.registerAndLogin();
    Session second = identity.session(first.userId(), first.email(), first.password());

    putStatus(first.userId(), "BLOCKED", admin.accessToken());

    assertThat(identity.refresh(first.refreshCookie()).getStatus().value()).isEqualTo(401);
    assertThat(identity.refresh(second.refreshCookie()).getStatus().value()).isEqualTo(401);
    assertThat(me(first.accessToken()).getStatus().value()).isEqualTo(401);
    assertThat(me(second.accessToken()).getStatus().value()).isEqualTo(401);
  }

  @Test
  @DisplayName("US2-3: desbloquear permite iniciar sesion; las sesiones previas no se recuperan")
  void shouldUnblockWithoutRecoveringOldSessions() {
    Session customer = identity.registerAndLogin();
    putStatus(customer.userId(), "BLOCKED", admin.accessToken());

    EntityExchangeResult<String> result = putStatus(customer.userId(), "ENABLED", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("status").asString())
        .isEqualTo("ENABLED");
    assertThat(identity.login(customer.email(), customer.password()).getStatus().value()).isEqualTo(200);
    assertThat(identity.refresh(customer.refreshCookie()).getStatus().value()).isEqualTo(401);
    assertThat(me(customer.accessToken()).getStatus().value()).isEqualTo(401);
  }

  @Test
  @DisplayName("US2-4 / FR-009: desbloquear reinicia el bloqueo temporal por intentos fallidos")
  void shouldClearTemporaryLockOnUnblock() {
    String email = "t" + UUID.randomUUID() + "@mail.cl";
    UUID id = identity.register(email, "Temporal");
    identity.failLogins(email, 5);
    assertThat(identity.login(email, IdentityTestClient.PASSWORD).getStatus().value()).isEqualTo(401);

    EntityExchangeResult<String> result = putStatus(id, "ENABLED", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode body = MAPPER.readTree(result.getResponseBody());
    assertThat(body.path("temporarilyLocked").asBoolean()).isFalse();
    assertThat(body.path("status").asString()).isEqualTo("ENABLED");
    assertThat(identity.login(email, IdentityTestClient.PASSWORD).getStatus().value()).isEqualTo(200);
    assertThat(events.statusEventsOf(id)).isEmpty();
  }

  @Test
  @DisplayName("US2-5 / FR-010: repetir la operacion responde 200 sin cambios (version, updatedAt) ni eventos")
  void shouldBeIdempotent() {
    UUID id = identity.register("t" + UUID.randomUUID() + "@mail.cl", "Idempotente");

    EntityExchangeResult<String> clean = putStatus(id, "ENABLED", admin.accessToken());
    assertThat(clean.getStatus().value()).isEqualTo(200);
    String createdUpdatedAt = MAPPER.readTree(clean.getResponseBody()).path("updatedAt").asString();
    assertThat(MAPPER.readTree(getDetail(id).getResponseBody()).path("createdAt").asString())
        .isEqualTo(createdUpdatedAt);

    assertThat(putStatus(id, "BLOCKED", admin.accessToken()).getStatus().value()).isEqualTo(200);
    int version = identity.tokenVersion(id);
    String updatedAt = MAPPER.readTree(getDetail(id).getResponseBody()).path("updatedAt").asString();

    EntityExchangeResult<String> again = putStatus(id, "BLOCKED", admin.accessToken());

    assertThat(again.getStatus().value()).isEqualTo(200);
    assertThat(identity.tokenVersion(id)).isEqualTo(version);
    assertThat(MAPPER.readTree(again.getResponseBody()).path("updatedAt").asString()).isEqualTo(updatedAt);
    assertThat(events.statusEventsOf(id)).hasSize(1);
  }

  @Test
  @DisplayName("US2-6 / FR-014: un administrador no puede bloquearse a si mismo")
  void shouldRejectSelfBlock() {
    EntityExchangeResult<String> result = putStatus(admin.userId(), "BLOCKED", admin.accessToken());

    assertProblem(result, 409, "urn:mangateca:problem:self-administration",
        "Un administrador no puede bloquear su cuenta ni cambiar su rol.");
    assertThat(MAPPER.readTree(getDetail(admin.userId()).getResponseBody()).path("status").asString())
        .isEqualTo("ENABLED");
  }

  @Test
  @DisplayName("US2-7 / FR-015: un administrador bloquea a otro y el bloqueado pierde el acceso; el unico restante no se bloquea")
  void shouldKeepAtLeastOneEnabledAdmin() {
    Session other = identity.registerAdminAndLogin();
    identity.blockOtherEnabledAdmins(admin.userId(), other.userId());

    assertThat(putStatus(other.userId(), "BLOCKED", admin.accessToken()).getStatus().value())
        .isEqualTo(200);

    JsonNode self = MAPPER.readTree(getDetail(admin.userId()).getResponseBody());
    assertThat(self.path("role").asString()).isEqualTo("ADMIN");
    assertThat(self.path("status").asString()).isEqualTo("ENABLED");
    assertThat(putStatus(admin.userId(), "BLOCKED", other.accessToken()).getStatus().value())
        .isEqualTo(401);
    assertProblem(
        putStatus(admin.userId(), "BLOCKED", admin.accessToken()),
        409,
        "urn:mangateca:problem:self-administration",
        "Un administrador no puede bloquear su cuenta ni cambiar su rol.");
  }

  @Test
  @DisplayName("US2-8: cuenta inexistente responde 404 user-not-found")
  void shouldRespondNotFoundForUnknownAccount() {
    assertProblem(
        putStatus(UUID.randomUUID(), "BLOCKED", admin.accessToken()),
        404,
        "urn:mangateca:problem:user-not-found",
        "La cuenta no existe.");
  }

  @Test
  @DisplayName("Edge Cases: cuerpo invalido o con campos no permitidos responde 400 en su campo y no cambia nada")
  void shouldRejectInvalidBodies() {
    Session customer = identity.registerAndLogin();
    String id = customer.userId().toString();

    assertInvalid(rawPut(id, "{\"status\":\"FOO\"}"), "status");
    assertInvalid(rawPut(id, "{}"), "status");
    assertInvalid(rawPut(id, "{\"status\":\"BLOCKED\",\"password\":\"x\"}"), "password");
    assertInvalid(rawPut(id, "{\"status\":\"BLOCKED\",\"email\":\"a@b.cl\"}"), "email");

    assertThat(MAPPER.readTree(getDetail(customer.userId()).getResponseBody()).path("status").asString())
        .isEqualTo("ENABLED");
    assertThat(identity.tokenVersion(customer.userId())).isZero();
  }

  @Test
  @DisplayName("FR-020: se publica UserStatusChanged solo en cambios efectivos, con el administrador autor")
  void shouldPublishStatusEventsOnEffectiveChangesOnly() {
    Session customer = identity.registerAndLogin();

    putStatus(customer.userId(), "BLOCKED", admin.accessToken());
    putStatus(customer.userId(), "BLOCKED", admin.accessToken());
    putStatus(customer.userId(), "ENABLED", admin.accessToken());
    putStatus(customer.userId(), "ENABLED", admin.accessToken());

    List<UserStatusChanged> published = events.statusEventsOf(customer.userId());
    assertThat(published)
        .extracting(UserStatusChanged::previous, UserStatusChanged::current)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(AccountStatus.ENABLED, AccountStatus.BLOCKED),
            org.assertj.core.groups.Tuple.tuple(AccountStatus.BLOCKED, AccountStatus.ENABLED));
    assertThat(published).allSatisfy(e -> assertThat(e.changedBy()).isEqualTo(admin.userId()));
  }

  private EntityExchangeResult<String> putStatus(UUID userId, String status, String token) {
    return client
        .put()
        .uri(USERS + userId + "/status")
        .header("Authorization", "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"status\":\"" + status + "\"}")
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> rawPut(String userId, String body) {
    return client
        .put()
        .uri(USERS + userId + "/status")
        .header("Authorization", "Bearer " + admin.accessToken())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> getDetail(UUID userId) {
    return client
        .get()
        .uri(USERS + userId)
        .header("Authorization", "Bearer " + admin.accessToken())
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> me(String accessToken) {
    return client
        .get()
        .uri("/api/v1/users/me")
        .header("Authorization", "Bearer " + accessToken)
        .exchange()
        .returnResult(String.class);
  }

  private static void assertProblem(
      EntityExchangeResult<String> result, int status, String type, String detail) {
    assertThat(result.getStatus().value()).isEqualTo(status);
    JsonNode problem = MAPPER.readTree(result.getResponseBody());
    assertThat(problem.path("type").asString()).isEqualTo(type);
    assertThat(problem.path("detail").asString()).isEqualTo(detail);
  }

  private static void assertInvalid(EntityExchangeResult<String> result, String field) {
    assertThat(result.getStatus().value()).isEqualTo(400);
    List<String> fields = new ArrayList<>();
    MAPPER.readTree(result.getResponseBody()).path("errors").forEach(e -> fields.add(e.path("field").asString()));
    assertThat(fields).contains(field);
  }
}

package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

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
class AdminUserRoleIT {

  private static final String USERS = "/api/v1/admin/users";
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
  @DisplayName("US3-1 / US3-3: promover responde ADMIN, el token previo cae y tras un login nuevo accede al panel")
  void shouldPromoteCustomerToAdmin() {
    Session customer = identity.registerAndLogin();

    EntityExchangeResult<String> result = putRole(customer.userId(), "ADMIN", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("role").asString()).isEqualTo("ADMIN");
    assertThat(list(customer.accessToken()).getStatus().value()).isEqualTo(401);
    Session fresh = identity.session(customer.userId(), customer.email(), customer.password());
    assertThat(list(fresh.accessToken()).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("US3-2: degradar a ADMIN->CUSTOMER invalida su token y tras un login nuevo recibe 403")
  void shouldDemoteAdminToCustomer() {
    Session other = identity.registerAdminAndLogin();
    assertThat(list(other.accessToken()).getStatus().value()).isEqualTo(200);

    EntityExchangeResult<String> result = putRole(other.userId(), "CUSTOMER", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("role").asString()).isEqualTo("CUSTOMER");
    assertThat(list(other.accessToken()).getStatus().value()).isEqualTo(401);
    Session fresh = identity.session(other.userId(), other.email(), other.password());
    assertThat(list(fresh.accessToken()).getStatus().value()).isEqualTo(403);
  }

  @Test
  @DisplayName("US3-3 / FR-012: un cambio efectivo revoca las sesiones de renovacion")
  void shouldRevokeRefreshSessionsOnEffectiveChange() {
    Session customer = identity.registerAndLogin();

    putRole(customer.userId(), "ADMIN", admin.accessToken());

    assertThat(identity.refresh(customer.refreshCookie()).getStatus().value()).isEqualTo(401);
  }

  @Test
  @DisplayName("US3-4: el mismo rol responde 200 sin cambios y conserva token y sesiones")
  void shouldIgnoreRoleChangeToSameRole() {
    Session customer = identity.registerAndLogin();
    int version = identity.tokenVersion(customer.userId());

    EntityExchangeResult<String> result = putRole(customer.userId(), "CUSTOMER", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(identity.tokenVersion(customer.userId())).isEqualTo(version);
    assertThat(me(customer.accessToken()).getStatus().value()).isEqualTo(200);
    assertThat(identity.refresh(customer.refreshCookie()).getStatus().value()).isEqualTo(200);
    assertThat(events.roleEventsOf(customer.userId())).isEmpty();
  }

  @Test
  @DisplayName("US3-5 / FR-014: un administrador no puede cambiar su propio rol")
  void shouldRejectSelfRoleChange() {
    EntityExchangeResult<String> result = putRole(admin.userId(), "CUSTOMER", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(409);
    JsonNode problem = MAPPER.readTree(result.getResponseBody());
    assertThat(problem.path("type").asString()).isEqualTo("urn:mangateca:problem:self-administration");
    assertThat(me(admin.accessToken()).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("US3-6 / FR-011: rol desconocido, ausente o campos no permitidos responden 400 sin cambios")
  void shouldRejectInvalidBodies() {
    Session customer = identity.registerAndLogin();
    UUID id = customer.userId();

    assertInvalid(rawPut(id, "{\"role\":\"ROOT\"}"), "role");
    assertInvalid(rawPut(id, "{}"), "role");
    assertInvalid(rawPut(id, "{\"role\":\"ADMIN\",\"password\":\"x\"}"), "password");

    assertThat(identity.tokenVersion(id)).isZero();
    assertThat(MAPPER.readTree(detail(id).getResponseBody()).path("role").asString()).isEqualTo("CUSTOMER");
  }

  @Test
  @DisplayName("US3-7 / FR-013: cambiar el rol de una cuenta bloqueada no la desbloquea")
  void shouldKeepBlockedAccountBlocked() {
    Session customer = identity.registerAndLogin();
    identity.block(customer.userId());

    EntityExchangeResult<String> result = putRole(customer.userId(), "ADMIN", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode body = MAPPER.readTree(result.getResponseBody());
    assertThat(body.path("role").asString()).isEqualTo("ADMIN");
    assertThat(body.path("status").asString()).isEqualTo("BLOCKED");
  }

  @Test
  @DisplayName("FR-015: un administrador bloqueado no cuenta como habilitado; cuenta inexistente responde 404")
  void shouldIgnoreBlockedAdminsAndRespondNotFound() {
    Session blockedAdmin = identity.registerAdminAndLogin();
    identity.blockOtherEnabledAdmins(admin.userId());

    EntityExchangeResult<String> result = putRole(blockedAdmin.userId(), "CUSTOMER", admin.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(putRole(UUID.randomUUID(), "ADMIN", admin.accessToken()).getStatus().value()).isEqualTo(404);
  }

  @Test
  @DisplayName("FR-020: se publica UserRoleChanged solo en cambios efectivos, con el administrador autor")
  void shouldPublishRoleEventsOnEffectiveChangesOnly() {
    Session customer = identity.registerAndLogin();

    putRole(customer.userId(), "ADMIN", admin.accessToken());
    putRole(customer.userId(), "ADMIN", admin.accessToken());

    List<UserRoleChanged> published = events.roleEventsOf(customer.userId());
    assertThat(published).hasSize(1);
    assertThat(published.getFirst().previous()).isEqualTo(Role.CUSTOMER);
    assertThat(published.getFirst().current()).isEqualTo(Role.ADMIN);
    assertThat(published.getFirst().changedBy()).isEqualTo(admin.userId());
  }

  private EntityExchangeResult<String> putRole(UUID userId, String role, String token) {
    return client
        .put()
        .uri(USERS + "/" + userId + "/role")
        .header("Authorization", "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"role\":\"" + role + "\"}")
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> rawPut(UUID userId, String body) {
    return client
        .put()
        .uri(USERS + "/" + userId + "/role")
        .header("Authorization", "Bearer " + admin.accessToken())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> list(String token) {
    return get(USERS + "?size=1", token);
  }

  private EntityExchangeResult<String> detail(UUID userId) {
    return get(USERS + "/" + userId, admin.accessToken());
  }

  private EntityExchangeResult<String> me(String token) {
    return get("/api/v1/users/me", token);
  }

  private EntityExchangeResult<String> get(String uri, String token) {
    return client
        .get()
        .uri(uri)
        .header("Authorization", "Bearer " + token)
        .exchange()
        .returnResult(String.class);
  }

  private static void assertInvalid(EntityExchangeResult<String> result, String field) {
    assertThat(result.getStatus().value()).isEqualTo(400);
    List<String> fields = new ArrayList<>();
    MAPPER.readTree(result.getResponseBody()).path("errors").forEach(e -> fields.add(e.path("field").asString()));
    assertThat(fields).contains(field);
  }
}

package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class ProfileIT {

  private static final String ME = "/api/v1/users/me";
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
  @DisplayName("Escenario 1 / FR-001: un usuario nuevo consulta su perfil con phone null y su rol")
  void shouldReturnProfileOfNewUser() {
    Session session = identity.registerAndLogin();

    EntityExchangeResult<String> result = get(ME, session.accessToken());

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode node = MAPPER.readTree(result.getResponseBody());
    assertThat(node.path("id").asString()).isEqualTo(session.userId().toString());
    assertThat(node.path("email").asString()).isEqualTo(session.email());
    assertThat(node.path("displayName").asString()).isEqualTo("Flow");
    assertThat(node.has("phone")).isTrue();
    assertThat(node.path("phone").isNull()).isTrue();
    assertThat(node.path("role").asString()).isEqualTo("CUSTOMER");
    assertThat(result.getResponseBody()).doesNotContainIgnoringCase("password");
  }

  @Test
  @DisplayName("Escenario 2 / FR-002 / FR-005: el nombre y el telefono actualizados se ven en /users/me y /auth/me")
  void shouldUpdateNameAndPhone() {
    Session session = identity.registerAndLogin();

    EntityExchangeResult<String> result =
        patch(session.accessToken(), "{\"displayName\":\"Ana Pérez\",\"phone\":\"+56912345678\"}");

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode updated = MAPPER.readTree(result.getResponseBody());
    assertThat(updated.path("displayName").asString()).isEqualTo("Ana Pérez");
    assertThat(updated.path("phone").asString()).isEqualTo("+56912345678");
    JsonNode profile = MAPPER.readTree(get(ME, session.accessToken()).getResponseBody());
    assertThat(profile.path("displayName").asString()).isEqualTo("Ana Pérez");
    assertThat(profile.path("phone").asString()).isEqualTo("+56912345678");
    JsonNode me = MAPPER.readTree(get("/api/v1/auth/me", session.accessToken()).getResponseBody());
    assertThat(me.path("displayName").asString()).isEqualTo("Ana Pérez");
  }

  @Test
  @DisplayName("Escenario 6: phone vacio elimina el telefono registrado en la respuesta y en BD")
  void shouldRemovePhone() {
    Session session = identity.registerAndLogin();
    patch(session.accessToken(), "{\"phone\":\"+56912345678\"}");

    EntityExchangeResult<String> result = patch(session.accessToken(), "{\"phone\":\"\"}");

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("phone").isNull()).isTrue();
    assertThat(row(session.userId()).get("phone")).isNull();
  }

  @Test
  @DisplayName("Escenario 7: cambiar solo el nombre conserva el telefono")
  void shouldKeepPhoneWhenOnlyNameChanges() {
    Session session = identity.registerAndLogin();
    patch(session.accessToken(), "{\"phone\":\"+56912345678\"}");

    EntityExchangeResult<String> result = patch(session.accessToken(), "{\"displayName\":\"Ana\"}");

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody()).path("phone").asString())
        .isEqualTo("+56912345678");
    assertThat(row(session.userId()).get("phone")).isEqualTo("+56912345678");
  }

  @Test
  @DisplayName("Escenarios 3 y 5 / FR-004: nombre en blanco o rol enviado responden 400 y la fila no cambia")
  void shouldRejectInvalidUpdateWithoutChanges() {
    Session session = identity.registerAndLogin();
    Map<String, Object> before = row(session.userId());

    EntityExchangeResult<String> blank = patch(session.accessToken(), "{\"displayName\":\"   \"}");
    EntityExchangeResult<String> role = patch(session.accessToken(), "{\"role\":\"ADMIN\"}");

    assertThat(blank.getStatus().value()).isEqualTo(400);
    assertThat(role.getStatus().value()).isEqualTo(400);
    assertThat(row(session.userId())).isEqualTo(before);
  }

  @Test
  @DisplayName("Edge Cases: PATCH {} responde 200 con el perfil igual")
  void shouldReturnSameProfileWhenNothingChanges() {
    Session session = identity.registerAndLogin();
    String before = get(ME, session.accessToken()).getResponseBody();

    EntityExchangeResult<String> result = patch(session.accessToken(), "{}");

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(result.getResponseBody())).isEqualTo(MAPPER.readTree(before));
  }

  @Test
  @DisplayName("Edge Cases: el nombre se guarda recortado")
  void shouldTrimDisplayName() {
    Session session = identity.registerAndLogin();

    EntityExchangeResult<String> result = patch(session.accessToken(), "{\"displayName\":\"  Ana  \"}");

    assertThat(MAPPER.readTree(result.getResponseBody()).path("displayName").asString())
        .isEqualTo("Ana");
    assertThat(row(session.userId()).get("display_name")).isEqualTo("Ana");
  }

  @Test
  @DisplayName("FR-020: un ADMIN consulta y actualiza su propio perfil con el mismo flujo")
  void shouldAllowAdminToManageOwnProfile() {
    Session registered = identity.registerAndLogin();
    jdbc.update("update users set role = 'ADMIN' where id = ?", registered.userId());
    Session admin =
        identity.session(registered.userId(), registered.email(), registered.password());

    EntityExchangeResult<String> result = patch(admin.accessToken(), "{\"displayName\":\"Admin\"}");

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode node = MAPPER.readTree(result.getResponseBody());
    assertThat(node.path("displayName").asString()).isEqualTo("Admin");
    assertThat(node.path("role").asString()).isEqualTo("ADMIN");
    assertThat(get(ME, admin.accessToken()).getStatus().value()).isEqualTo(200);
  }

  private Map<String, Object> row(UUID userId) {
    return jdbc.queryForMap(
        "select display_name, phone, role, updated_at from users where id = ?", userId);
  }

  private EntityExchangeResult<String> get(String uri, @Nullable String token) {
    RestTestClient.RequestHeadersSpec<?> request = client.get().uri(uri);
    if (token != null) {
      request = request.header("Authorization", "Bearer " + token);
    }
    return request.exchange().returnResult(String.class);
  }

  private EntityExchangeResult<String> patch(String token, String body) {
    return client
        .patch()
        .uri(ME)
        .header("Authorization", "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .returnResult(String.class);
  }
}

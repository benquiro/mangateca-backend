package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class AddressBookIT {

  private static final String ADDRESSES = "/api/v1/users/me/addresses";
  private static final String DEFAULT_ADDRESS = "/api/v1/users/me/default-address";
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
  @DisplayName("Escenario 1 / FR-009: la primera direccion con makeDefault false queda predeterminada")
  void shouldMakeFirstAddressDefault() {
    Session session = identity.registerAndLogin();

    EntityExchangeResult<String> result = create(session, "Ana", false);

    assertThat(result.getStatus().value()).isEqualTo(201);
    JsonNode node = json(result);
    assertThat(node.path("isDefault").asBoolean()).isTrue();
    assertThat(result.getResponseHeaders().getFirst("Location"))
        .isEqualTo(ADDRESSES + "/" + node.path("id").asString());
  }

  @Test
  @DisplayName("Escenario 2 / FR-010: una segunda con makeDefault true pasa a ser la predeterminada")
  void shouldMoveDefaultOnCreate() {
    Session session = identity.registerAndLogin();
    UUID first = id(create(session, "Ana", false));

    JsonNode second = json(create(session, "Beto", true));

    assertThat(second.path("isDefault").asBoolean()).isTrue();
    assertThat(isDefaultInDb(first)).isFalse();
    assertThat(isDefaultInDb(UUID.fromString(second.path("id").asString()))).isTrue();
  }

  @Test
  @DisplayName("Escenario 3 / FR-012: el listado trae solo las propias, predeterminada primero y el resto por createdAt descendente")
  void shouldListOwnAddressesInOrder() {
    Session session = identity.registerAndLogin();
    Session other = identity.registerAndLogin();
    create(other, "Ajena", false);
    UUID first = id(create(session, "Uno", false));
    UUID second = id(create(session, "Dos", false));
    UUID third = id(create(session, "Tres", false));

    EntityExchangeResult<String> result = get(ADDRESSES, session);

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode node = json(result);
    List<String> ids = new ArrayList<>();
    node.path("content").forEach(a -> ids.add(a.path("id").asString()));
    assertThat(ids).containsExactly(first.toString(), third.toString(), second.toString());
    assertThat(node.path("page").path("totalElements").asLong()).isEqualTo(3);
  }

  @Test
  @DisplayName("Escenario 4 / FR-012: PUT valido responde 200 y actualiza la BD")
  void shouldUpdateAddress() {
    Session session = identity.registerAndLogin();
    UUID id = id(create(session, "Ana", false));

    EntityExchangeResult<String> result =
        send("PUT", ADDRESSES + "/" + id, session, address("Beatriz", false).put("commune", "Ñuñoa"));

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(json(result).path("recipient").asString()).isEqualTo("Beatriz");
    Map<String, Object> row =
        jdbc.queryForMap("select recipient, commune, is_default from shipping_addresses where id = ?", id);
    assertThat(row.get("recipient")).isEqualTo("Beatriz");
    assertThat(row.get("commune")).isEqualTo("Ñuñoa");
    assertThat(row.get("is_default")).isEqualTo(true);
  }

  @Test
  @DisplayName("Escenario 5 / FR-010: PUT /default-address deja exactamente una fila is_default")
  void shouldChangeDefaultAddress() {
    Session session = identity.registerAndLogin();
    create(session, "Ana", false);
    UUID second = id(create(session, "Beto", false));

    EntityExchangeResult<String> result = makeDefault(session, second);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(json(result).path("id").asString()).isEqualTo(second.toString());
    assertThat(json(result).path("isDefault").asBoolean()).isTrue();
    assertThat(defaultIds(session.userId())).containsExactly(second);
  }

  @Test
  @DisplayName("Escenario 6: DELETE de una no predeterminada responde 204 y la predeterminada no cambia")
  void shouldDeleteNonDefaultAddress() {
    Session session = identity.registerAndLogin();
    UUID first = id(create(session, "Ana", false));
    UUID second = id(create(session, "Beto", false));

    EntityExchangeResult<String> result = send("DELETE", ADDRESSES + "/" + second, session, null);

    assertThat(result.getStatus().value()).isEqualTo(204);
    assertThat(listedIds(session)).containsExactly(first.toString());
    assertThat(defaultIds(session.userId())).containsExactly(first);
  }

  @Test
  @DisplayName("Escenario 7 / FR-011: al eliminar la predeterminada la mas reciente restante pasa a serlo")
  void shouldInheritDefaultOnDelete() {
    Session session = identity.registerAndLogin();
    UUID first = id(create(session, "Ana", false));
    id(create(session, "Beto", false));
    UUID third = id(create(session, "Carla", false));

    EntityExchangeResult<String> result = send("DELETE", ADDRESSES + "/" + first, session, null);

    assertThat(result.getStatus().value()).isEqualTo(204);
    assertThat(defaultIds(session.userId())).containsExactly(third);
  }

  @Test
  @DisplayName("Escenario 8 / FR-008: con 10 direcciones POST responde 409 address-limit-reached y siguen 10")
  void shouldRejectEleventhAddress() {
    Session session = identity.registerAndLogin();
    for (int i = 0; i < 10; i++) {
      assertThat(create(session, "Persona " + i, false).getStatus().value()).isEqualTo(201);
    }

    EntityExchangeResult<String> result = create(session, "Once", true);

    assertThat(result.getStatus().value()).isEqualTo(409);
    assertThat(json(result).path("type").asString())
        .isEqualTo("urn:mangateca:problem:address-limit-reached");
    assertThat(count(session.userId())).isEqualTo(10);
  }

  @Test
  @DisplayName("Escenario 9 / FR-007: POST con recipient vacio responde 400 sin crear filas")
  void shouldRejectBlankRecipient() {
    Session session = identity.registerAndLogin();

    EntityExchangeResult<String> result = send("POST", ADDRESSES, session, address("", false));

    assertThat(result.getStatus().value()).isEqualTo(400);
    List<String> fields = new ArrayList<>();
    json(result).path("errors").forEach(e -> fields.add(e.path("field").asString()));
    assertThat(fields).containsExactly("recipient");
    assertThat(count(session.userId())).isZero();
  }

  @Test
  @DisplayName("Escenario 10 / FR-013 / SC-003: las direcciones ajenas responden el mismo 404 que una inexistente y no cambian")
  void shouldHideOtherUsersAddresses() {
    Session owner = identity.registerAndLogin();
    Session intruder = identity.registerAndLogin();
    create(owner, "Dueña", false);
    UUID target = id(create(owner, "Objetivo", false));
    create(intruder, "Propia", false);
    Map<String, Object> before = row(target);
    UUID missing = UUID.randomUUID();

    List<EntityExchangeResult<String>> foreign =
        List.of(
            get(ADDRESSES + "/" + target, intruder),
            send("PUT", ADDRESSES + "/" + target, intruder, address("Hack", true)),
            send("DELETE", ADDRESSES + "/" + target, intruder, null),
            makeDefault(intruder, target));
    List<EntityExchangeResult<String>> unknown =
        List.of(
            get(ADDRESSES + "/" + missing, intruder),
            send("PUT", ADDRESSES + "/" + missing, intruder, address("Hack", true)),
            send("DELETE", ADDRESSES + "/" + missing, intruder, null),
            makeDefault(intruder, missing));

    for (int i = 0; i < foreign.size(); i++) {
      EntityExchangeResult<String> f = foreign.get(i);
      EntityExchangeResult<String> u = unknown.get(i);
      assertThat(f.getStatus().value()).isEqualTo(404);
      assertThat(u.getStatus().value()).isEqualTo(404);
      JsonNode foreignBody = withoutInstance(f);
      assertThat(foreignBody.path("type").asString())
          .isEqualTo("urn:mangateca:problem:address-not-found");
      assertThat(foreignBody.path("detail").asString()).isEqualTo("Dirección no encontrada.");
      assertThat(foreignBody).isEqualTo(withoutInstance(u));
    }
    assertThat(row(target)).isEqualTo(before);
  }

  @Test
  @DisplayName("Edge Cases: eliminar la unica deja el listado vacio")
  void shouldEmptyListWhenDeletingOnlyAddress() {
    Session session = identity.registerAndLogin();
    UUID only = id(create(session, "Ana", false));

    send("DELETE", ADDRESSES + "/" + only, session, null);

    JsonNode node = json(get(ADDRESSES, session));
    assertThat(node.path("content").isEmpty()).isTrue();
    assertThat(node.path("page").path("totalElements").asLong()).isZero();
  }

  @Test
  @DisplayName("Edge Cases: los textos se guardan recortados")
  void shouldStoreStrippedTexts() {
    Session session = identity.registerAndLogin();
    ObjectNode body =
        address("  Ana  ", false)
            .put("street", "  Calle 1  ")
            .put("complement", "  Depto 5  ")
            .put("commune", "  Providencia  ")
            .put("postalCode", " 7500000 ");

    UUID id = id(send("POST", ADDRESSES, session, body));

    Map<String, Object> row = row(id);
    assertThat(row.get("recipient")).isEqualTo("Ana");
    assertThat(row.get("street")).isEqualTo("Calle 1");
    assertThat(row.get("complement")).isEqualTo("Depto 5");
    assertThat(row.get("commune")).isEqualTo("Providencia");
    assertThat(row.get("postal_code")).isEqualTo("7500000");
  }

  @Test
  @DisplayName("FR-007: complement y postalCode ausentes llegan null en la respuesta")
  void shouldReturnNullOptionals() {
    Session session = identity.registerAndLogin();

    JsonNode node = json(create(session, "Ana", false));

    assertThat(node.has("complement")).isTrue();
    assertThat(node.path("complement").isNull()).isTrue();
    assertThat(node.has("postalCode")).isTrue();
    assertThat(node.path("postalCode").isNull()).isTrue();
    assertThat(node.path("region").asString()).isEqualTo("RM");
    assertThat(node.path("phone").asString()).isEqualTo("+56912345678");
  }

  private static ObjectNode address(String recipient, boolean makeDefault) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put("recipient", recipient);
    node.put("phone", "+56 9 1234 5678");
    node.put("street", "Av. Providencia 123");
    node.put("commune", "Providencia");
    node.put("region", "RM");
    node.put("makeDefault", makeDefault);
    return node;
  }

  private EntityExchangeResult<String> create(Session session, String recipient, boolean makeDefault) {
    return send("POST", ADDRESSES, session, address(recipient, makeDefault));
  }

  private EntityExchangeResult<String> makeDefault(Session session, UUID addressId) {
    return send(
        "PUT", DEFAULT_ADDRESS, session, MAPPER.createObjectNode().put("addressId", addressId.toString()));
  }

  private EntityExchangeResult<String> get(String uri, Session session) {
    return client
        .get()
        .uri(uri)
        .header("Authorization", "Bearer " + session.accessToken())
        .exchange()
        .returnResult(String.class);
  }

  private EntityExchangeResult<String> send(
      String method, String uri, Session session, @Nullable JsonNode body) {
    RestTestClient.RequestBodySpec spec =
        client
            .method(HttpMethod.valueOf(method))
            .uri(uri)
            .header("Authorization", "Bearer " + session.accessToken());
    RestTestClient.RequestHeadersSpec<?> ready =
        body == null
            ? spec
            : spec.contentType(MediaType.APPLICATION_JSON).body(MAPPER.writeValueAsString(body));
    return ready.exchange().returnResult(String.class);
  }

  private List<String> listedIds(Session session) {
    List<String> ids = new ArrayList<>();
    json(get(ADDRESSES, session)).path("content").forEach(a -> ids.add(a.path("id").asString()));
    return ids;
  }

  private List<UUID> defaultIds(UUID userId) {
    return jdbc.queryForList(
        "select id from shipping_addresses where user_id = ? and is_default", UUID.class, userId);
  }

  private boolean isDefaultInDb(UUID id) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject("select is_default from shipping_addresses where id = ?", Boolean.class, id));
  }

  private int count(UUID userId) {
    Integer count =
        jdbc.queryForObject(
            "select count(*) from shipping_addresses where user_id = ?", Integer.class, userId);
    return count == null ? 0 : count;
  }

  private Map<String, Object> row(UUID id) {
    return jdbc.queryForMap("select * from shipping_addresses where id = ?", id);
  }

  private static JsonNode json(EntityExchangeResult<String> result) {
    return MAPPER.readTree(result.getResponseBody());
  }

  private static UUID id(EntityExchangeResult<String> result) {
    assertThat(result.getStatus().value()).isEqualTo(201);
    return UUID.fromString(json(result).path("id").asString());
  }

  private static JsonNode withoutInstance(EntityExchangeResult<String> result) {
    ObjectNode node = (ObjectNode) json(result);
    node.remove("instance");
    node.remove("requestId"); // unico por peticion (feature 016)
    return node;
  }
}

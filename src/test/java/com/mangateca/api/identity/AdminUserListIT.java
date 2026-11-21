package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class AdminUserListIT {

  private static final String USERS = "/api/v1/admin/users";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Set<String> LIST_FIELDS =
      Set.of("id", "email", "displayName", "role", "status", "temporarilyLocked", "createdAt");

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TestTokens testTokens;

  private IdentityTestClient identity;
  private Session admin;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    admin = identity.registerAdminAndLogin();
  }

  @Test
  @DisplayName("US1-1 / FR-004 / FR-005: lista paginada, mas reciente primero y solo campos permitidos")
  void shouldListAccountsNewestFirstWithOnlyAllowedFields() {
    Session customer = identity.registerAndLogin();

    EntityExchangeResult<String> result = get(USERS + "?size=100");

    assertThat(result.getStatus().value()).isEqualTo(200);
    JsonNode content = MAPPER.readTree(result.getResponseBody()).path("content");
    assertThat(content.size()).isGreaterThanOrEqualTo(2);
    List<String> createdAt = new ArrayList<>();
    for (JsonNode item : content) {
      assertThat(fieldNames(item)).isEqualTo(new TreeSet<>(LIST_FIELDS));
      createdAt.add(item.path("createdAt").asString());
    }
    assertThat(createdAt).isSortedAccordingTo(java.util.Comparator.reverseOrder());
    assertThat(ids(content)).contains(customer.userId().toString(), admin.userId().toString());
  }

  @Test
  @DisplayName("US1-2: el filtro por rol devuelve solo ese rol")
  void shouldFilterByRole() {
    identity.registerAndLogin();

    JsonNode content = content(get(USERS + "?role=ADMIN&size=100"));

    assertThat(content.size()).isGreaterThanOrEqualTo(1);
    for (JsonNode item : content) {
      assertThat(item.path("role").asString()).isEqualTo("ADMIN");
    }
    assertThat(ids(content)).contains(admin.userId().toString());
  }

  @Test
  @DisplayName("US1-3 / FR-002: filtro por estado y combinacion de filtros (interseccion)")
  void shouldFilterByStatusAndCombineFilters() {
    String prefix = prefix();
    UUID blocked = identity.register(prefix + "blocked@mail.cl", "Bloqueada");
    UUID enabled = identity.register(prefix + "enabled@mail.cl", "Habilitada");
    identity.block(blocked);

    JsonNode onlyBlocked = content(get(USERS + "?status=BLOCKED&size=100"));
    for (JsonNode item : onlyBlocked) {
      assertThat(item.path("status").asString()).isEqualTo("BLOCKED");
    }
    assertThat(ids(onlyBlocked)).contains(blocked.toString()).doesNotContain(enabled.toString());

    JsonNode combined = content(get(USERS + "?role=CUSTOMER&status=BLOCKED&q=" + prefix));
    assertThat(ids(combined)).containsExactly(blocked.toString());
    JsonNode none = content(get(USERS + "?role=ADMIN&status=BLOCKED&q=" + prefix));
    assertThat(none.size()).isZero();
  }

  @Test
  @DisplayName("US1-4 / FR-003: q busca en correo o nombre sin distinguir mayusculas, recorta y escapa %")
  void shouldSearchByEmailOrNameIgnoringCaseAndEscapingWildcards() {
    String prefix = prefix();
    UUID ana = identity.register(prefix + "ana.perez@mail.cl", "Ana Pérez");

    for (String q : List.of("PEREZ", "ana.p", "  PEREZ  ", "Pérez", "")) {
      assertThat(ids(content(get(USERS + "?q={q}&size=100", q)))).as("q='%s'", q).contains(ana.toString());
    }

    JsonNode percent = content(get(USERS + "?q={q}&size=100", "%"));
    assertThat(ids(percent)).doesNotContain(ana.toString());
    for (JsonNode item : percent) {
      assertThat(item.path("email").asString() + item.path("displayName").asString()).contains("%");
    }
  }

  @Test
  @DisplayName("US1-5: size mayor que 100 se recorta; size 0 y page negativa dan 400")
  void shouldClampSizeAndRejectInvalidPagination() {
    EntityExchangeResult<String> big = get(USERS + "?size=500");
    assertThat(big.getStatus().value()).isEqualTo(200);
    assertThat(MAPPER.readTree(big.getResponseBody()).path("page").path("size").asInt()).isEqualTo(100);

    assertInvalid(get(USERS + "?size=0"), "size");
    assertInvalid(get(USERS + "?page=-1"), "page");
  }

  @Test
  @DisplayName("Edge Cases: role o status desconocidos y q de mas de 100 caracteres dan 400 con su campo")
  void shouldRejectUnknownFiltersAndLongSearch() {
    assertInvalid(get(USERS + "?role=ROOT"), "role");
    assertInvalid(get(USERS + "?status=FOO"), "status");
    assertInvalid(get(USERS + "?q=" + "a".repeat(101)), "q");
    assertThat(get(USERS + "?q=" + "a".repeat(100)).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("FR-004: una cuenta con bloqueo temporal sigue ENABLED y marca temporarilyLocked")
  void shouldFlagTemporaryLockWithoutChangingStatus() {
    String email = prefix() + "locked@mail.cl";
    UUID id = identity.register(email, "Bloqueo Temporal");
    identity.lockTemporarily(id);

    JsonNode item = MAPPER.readTree(get(USERS + "/" + id).getResponseBody());

    assertThat(item.path("status").asString()).isEqualTo("ENABLED");
    assertThat(item.path("temporarilyLocked").asBoolean()).isTrue();
  }

  @Test
  @DisplayName("US1-6 / US1-7 / FR-006: detalle con updatedAt; 404 si no existe; 400 si el id esta mal formado")
  void shouldReturnDetailAndHandleUnknownOrMalformedIds() {
    Session customer = identity.registerAndLogin();

    EntityExchangeResult<String> detail = get(USERS + "/" + customer.userId());
    assertThat(detail.getStatus().value()).isEqualTo(200);
    JsonNode body = MAPPER.readTree(detail.getResponseBody());
    Set<String> expected = new TreeSet<>(LIST_FIELDS);
    expected.add("updatedAt");
    expected.add("orderCount");
    expected.add("reviewCount");
    assertThat(fieldNames(body)).isEqualTo(expected);
    assertThat(body.path("orderCount").asLong()).isZero();
    assertThat(body.path("reviewCount").asLong()).isZero();
    assertThat(body.path("email").asString()).isEqualTo(customer.email());
    assertThat(body.path("role").asString()).isEqualTo("CUSTOMER");
    assertThat(body.path("status").asString()).isEqualTo("ENABLED");

    EntityExchangeResult<String> missing = get(USERS + "/" + UUID.randomUUID());
    assertThat(missing.getStatus().value()).isEqualTo(404);
    JsonNode problem = MAPPER.readTree(missing.getResponseBody());
    assertThat(problem.path("type").asString()).isEqualTo("urn:mangateca:problem:user-not-found");
    assertThat(problem.path("detail").asString()).isEqualTo("La cuenta no existe.");

    assertThat(get(USERS + "/not-a-uuid").getStatus().value()).isEqualTo(400);
  }

  @Test
  @DisplayName("US1-8 / FR-017: CUSTOMER recibe 403 y sin token 401")
  void shouldRejectCustomersAndAnonymous() {
    Session customer = identity.registerAndLogin();
    String id = customer.userId().toString();

    assertThat(getAs(USERS, customer.accessToken()).getStatus().value()).isEqualTo(403);
    assertThat(getAs(USERS + "/" + id, customer.accessToken()).getStatus().value()).isEqualTo(403);
    assertThat(client.get().uri(USERS).exchange().returnResult(String.class).getStatus().value())
        .isEqualTo(401);
    assertThat(client.get().uri(USERS + "/" + id).exchange().returnResult(String.class).getStatus().value())
        .isEqualTo(401);
    String legacyCustomer = testTokens.token(id, List.of("CUSTOMER"));
    assertThat(getAs(USERS, legacyCustomer).getStatus().value()).isEqualTo(403);
  }

  private static String prefix() {
    return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + ".";
  }

  private EntityExchangeResult<String> get(String uri, Object... uriVariables) {
    return exchange(uri, admin.accessToken(), uriVariables);
  }

  private EntityExchangeResult<String> getAs(String uri, String token) {
    return exchange(uri, token);
  }

  private EntityExchangeResult<String> exchange(String uri, String token, Object... uriVariables) {
    return client
        .get()
        .uri(uri, uriVariables)
        .header("Authorization", "Bearer " + token)
        .exchange()
        .returnResult(String.class);
  }

  private static JsonNode content(EntityExchangeResult<String> result) {
    assertThat(result.getStatus().value()).isEqualTo(200);
    return MAPPER.readTree(result.getResponseBody()).path("content");
  }

  private static List<String> ids(JsonNode content) {
    List<String> ids = new ArrayList<>();
    content.forEach(item -> ids.add(item.path("id").asString()));
    return ids;
  }

  private static Set<String> fieldNames(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.propertyNames().forEach(names::add);
    return names;
  }

  private static void assertInvalid(EntityExchangeResult<String> result, String field) {
    assertThat(result.getStatus().value()).isEqualTo(400);
    JsonNode errors = MAPPER.readTree(result.getResponseBody()).path("errors");
    List<String> fields = new ArrayList<>();
    errors.forEach(e -> fields.add(e.path("field").asString()));
    assertThat(fields).contains(field);
  }
}

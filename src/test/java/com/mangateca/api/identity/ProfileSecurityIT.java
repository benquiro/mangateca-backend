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
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class ProfileSecurityIT {

  private static final String ME = "/api/v1/users/me";
  private static final String ADDRESSES = ME + "/addresses";
  private static final String ADDRESS_PHONE = "+56987654321";
  private static final String ADDRESS_STREET = "Calle Secreta 4321";
  private static final String ADDRESS_BODY =
      "{\"recipient\":\"Ana\",\"phone\":\""
          + ADDRESS_PHONE
          + "\",\"street\":\""
          + ADDRESS_STREET
          + "\",\"commune\":\"Providencia\",\"region\":\"RM\",\"makeDefault\":false}";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TestTokens tokens;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
  }

  /** Las 9 operaciones del contrato, con un cuerpo válido cuando lo requieren. */
  private record Operation(HttpMethod method, String uri, @Nullable String body) {}

  private static List<Operation> operations(UUID addressId) {
    String address = ADDRESSES + "/" + addressId;
    return List.of(
        new Operation(HttpMethod.GET, ME, null),
        new Operation(HttpMethod.PATCH, ME, "{\"displayName\":\"Otro Nombre\"}"),
        new Operation(
            HttpMethod.PUT,
            ME + "/password",
            "{\"currentPassword\":\""
                + IdentityTestClient.PASSWORD
                + "\",\"newPassword\":\"Otra-clave-456\"}"),
        new Operation(HttpMethod.GET, ADDRESSES, null),
        new Operation(HttpMethod.POST, ADDRESSES, ADDRESS_BODY),
        new Operation(HttpMethod.GET, address, null),
        new Operation(HttpMethod.PUT, address, ADDRESS_BODY),
        new Operation(HttpMethod.DELETE, address, null),
        new Operation(
            HttpMethod.PUT, ME + "/default-address", "{\"addressId\":\"" + addressId + "\"}"));
  }

  @Test
  @DisplayName("US1 escenario 8 / FR-020: sin token, las 9 operaciones responden 401 con ProblemDetail")
  void shouldRejectAnonymousRequests() {
    for (Operation operation : operations(UUID.randomUUID())) {
      EntityExchangeResult<String> result = exchange(operation, null);

      assertThat(result.getStatus().value()).as(operation.toString()).isEqualTo(401);
      assertThat(result.getResponseHeaders().getFirst("WWW-Authenticate"))
          .as(operation.toString())
          .startsWith("Bearer");
      assertThat(result.getResponseHeaders().getContentType())
          .as(operation.toString())
          .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }
  }

  @Test
  @DisplayName("Edge Cases / FR-020: usuario deshabilitado con token vigente → 401 en las 9 operaciones sin cambios")
  void shouldRejectDisabledUserWithoutChanges() {
    Session session = identity.registerAndLogin();
    UUID addressId = createAddress(session.accessToken());
    identity.disable(session.userId());
    Map<String, Object> userBefore = userRow(session.userId());
    List<Map<String, Object>> addressesBefore = addressRows(session.userId());

    for (Operation operation : operations(addressId)) {
      EntityExchangeResult<String> result = exchange(operation, session.accessToken());

      assertThat(result.getStatus().value()).as(operation.toString()).isEqualTo(401);
    }

    assertThat(userRow(session.userId())).isEqualTo(userBefore);
    assertThat(addressRows(session.userId())).isEqualTo(addressesBefore);
  }

  @Test
  @DisplayName("FR-020 / research R9: un token con un rol distinto de CUSTOMER/ADMIN → 403")
  void shouldForbidUnknownRole() {
    String token = tokens.token(UUID.randomUUID().toString(), List.of("AUDITOR"));

    EntityExchangeResult<String> result = exchange(new Operation(HttpMethod.GET, ME, null), token);

    assertThat(result.getStatus().value()).isEqualTo(403);
  }

  @Test
  @DisplayName("FR-020: un ADMIN real gestiona su libreta y cambia su contraseña con el mismo flujo")
  void shouldAdmitAdminOnAddressBookAndPasswordChange() {
    Session registered = identity.registerAndLogin();
    jdbc.update("update users set role = 'ADMIN' where id = ?", registered.userId());
    Session admin =
        identity.session(registered.userId(), registered.email(), registered.password());

    UUID addressId = createAddress(admin.accessToken());
    passwordChange(admin.accessToken(), IdentityTestClient.PASSWORD, "Admin-clave-456", 204);

    assertThat(addressRows(admin.userId()))
        .singleElement()
        .satisfies(row -> assertThat(row.get("id")).isEqualTo(addressId));
    assertThat(identity.login(admin.email(), "Admin-clave-456").getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("FR-019 / SC-006: ni los logs ni las respuestas exponen contraseñas, hashes ni datos de la dirección")
  void shouldNotLeakSecretsOrPersonalData(CapturedOutput output) {
    Session session = identity.registerAndLogin();
    String token = session.accessToken();
    String current = IdentityTestClient.PASSWORD;
    String next = "Nueva-clave-789";
    List<String> bodies = new ArrayList<>();

    bodies.add(exchange(new Operation(HttpMethod.GET, ME, null), token).getResponseBody());
    bodies.add(
        exchange(new Operation(HttpMethod.PATCH, ME, "{\"displayName\":\"Ana\"}"), token)
            .getResponseBody());
    EntityExchangeResult<String> created =
        exchange(new Operation(HttpMethod.POST, ADDRESSES, ADDRESS_BODY), token);
    assertThat(created.getStatus().value()).isEqualTo(201);
    bodies.add(passwordChange(token, "Incorrecta-000", next, 400));
    bodies.add(passwordChange(token, current, current, 400));
    bodies.add(passwordChange(token, current, next, 204));

    String logs = output.getAll();
    for (String secret : List.of(current, next, "Incorrecta-000", "{bcrypt}", "$2a$", "$2b$", "$2y$")) {
      assertThat(logs).as("logs").doesNotContain(secret);
      assertThat(bodies).allSatisfy(body -> assertThat(String.valueOf(body)).doesNotContain(secret));
    }
    assertThat(logs).doesNotContain(ADDRESS_PHONE).doesNotContain(ADDRESS_STREET);
  }

  private String passwordChange(String token, String current, String next, int expectedStatus) {
    EntityExchangeResult<String> result =
        exchange(
            new Operation(
                HttpMethod.PUT,
                ME + "/password",
                "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}"),
            token);
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    return String.valueOf(result.getResponseBody());
  }

  private UUID createAddress(String token) {
    EntityExchangeResult<String> result =
        exchange(new Operation(HttpMethod.POST, ADDRESSES, ADDRESS_BODY), token);
    assertThat(result.getStatus().value()).isEqualTo(201);
    return UUID.fromString(MAPPER.readTree(result.getResponseBody()).path("id").asString());
  }

  private Map<String, Object> userRow(UUID userId) {
    return jdbc.queryForMap(
        "select display_name, phone, password_hash, failed_login_attempts, updated_at"
            + " from users where id = ?",
        userId);
  }

  private List<Map<String, Object>> addressRows(UUID userId) {
    return jdbc.queryForList(
        "select * from shipping_addresses where user_id = ? order by id", userId);
  }

  private EntityExchangeResult<String> exchange(Operation operation, @Nullable String token) {
    RestTestClient.RequestBodySpec spec = client.method(operation.method()).uri(operation.uri());
    if (token != null) {
      spec = spec.header("Authorization", "Bearer " + token);
    }
    String body = operation.body();
    if (body != null) {
      return spec.contentType(MediaType.APPLICATION_JSON)
          .body(body)
          .exchange()
          .returnResult(String.class);
    }
    return spec.exchange().returnResult(String.class);
  }
}

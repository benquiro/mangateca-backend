package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.ProblemDetailsAssertions;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class UserAdministrationSecurityIT {

  private static final String USERS = "/api/v1/admin/users";

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
  }

  @Test
  @DisplayName("FR-017: sin token las 4 operaciones responden 401 con ProblemDetail")
  void shouldRejectAnonymousCallsOnAllOperations() {
    String id = UUID.randomUUID().toString();

    assertAnonymous(client.get().uri(USERS).exchange().returnResult(String.class), USERS);
    assertAnonymous(client.get().uri(USERS + "/" + id).exchange().returnResult(String.class), USERS + "/" + id);
    assertAnonymous(
        client.put().uri(USERS + "/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
            .body("{\"status\":\"BLOCKED\"}").exchange().returnResult(String.class),
        USERS + "/" + id + "/status");
    assertAnonymous(
        client.put().uri(USERS + "/" + id + "/role").contentType(MediaType.APPLICATION_JSON)
            .body("{\"role\":\"ADMIN\"}").exchange().returnResult(String.class),
        USERS + "/" + id + "/role");
  }

  @Test
  @DisplayName("FR-017 / SC-005: un CUSTOMER recibe 403 en las 4 operaciones y nada cambia")
  void shouldForbidCustomersOnAllOperationsWithoutSideEffects() {
    Session customer = identity.registerAndLogin();
    Session target = identity.registerAndLogin();
    String token = customer.accessToken();
    String id = target.userId().toString();

    List<EntityExchangeResult<String>> results = new ArrayList<>();
    results.add(call("GET", USERS, null, token));
    results.add(call("GET", USERS + "/" + id, null, token));
    results.add(call("PUT", USERS + "/" + id + "/status", "{\"status\":\"BLOCKED\"}", token));
    results.add(call("PUT", USERS + "/" + id + "/role", "{\"role\":\"ADMIN\"}", token));
    results.add(call("PUT", USERS + "/" + customer.userId() + "/role", "{\"role\":\"ADMIN\"}", token));

    for (EntityExchangeResult<String> result : results) {
      ProblemDetailsAssertions.assertProblemDetails(
          result, 403, result.getUrl().getPath());
    }
    assertThat(userRepository.findById(target.userId()).orElseThrow().isEnabled()).isTrue();
    assertThat(identity.tokenVersion(target.userId())).isZero();
    assertThat(identity.tokenVersion(customer.userId())).isZero();
    assertThat(userRepository.findById(customer.userId()).orElseThrow().getRole())
        .isEqualTo(Role.CUSTOMER);
  }

  @Test
  @DisplayName("FR-005 / SC-006: ni respuestas ni logs contienen contrasenas, hashes, tokens, cookies ni correos")
  void shouldNeverLeakSecretsInResponsesOrLogs(CapturedOutput output) {
    Session admin = identity.registerAdminAndLogin();
    Session subject = identity.registerAndLogin();
    String id = subject.userId().toString();
    String bearer = admin.accessToken();

    List<EntityExchangeResult<String>> results = new ArrayList<>();
    results.add(call("GET", USERS + "?size=100", null, bearer));
    results.add(call("GET", USERS + "/" + id, null, bearer));
    results.add(call("PUT", USERS + "/" + id + "/status", "{\"status\":\"BLOCKED\"}", bearer));
    results.add(call("PUT", USERS + "/" + id + "/status", "{\"status\":\"ENABLED\"}", bearer));
    results.add(call("PUT", USERS + "/" + id + "/role", "{\"role\":\"ADMIN\"}", bearer));

    List<String> secrets =
        List.of(
            IdentityTestClient.PASSWORD,
            "{bcrypt}",
            "$2a$",
            "$2b$",
            "passwordHash",
            "password_hash",
            admin.accessToken(),
            admin.refreshCookie(),
            subject.accessToken(),
            subject.refreshCookie());
    for (EntityExchangeResult<String> result : results) {
      assertThat(result.getStatus().value()).isEqualTo(200);
      assertThat(result.getResponseBody()).doesNotContain(secrets);
    }
    assertThat(output.getAll()).doesNotContain(secrets);
    List<String> serviceLogs =
        output.getAll().lines().filter(line -> line.contains("UserAdministrationService")).toList();
    assertThat(serviceLogs).isNotEmpty();
    assertThat(serviceLogs)
        .allSatisfy(line -> assertThat(line).doesNotContain(subject.email(), admin.email()));
  }

  private static void assertAnonymous(EntityExchangeResult<String> result, String path) {
    ProblemDetailsAssertions.assertProblemDetails(result, 401, path);
  }

  private EntityExchangeResult<String> call(String method, String uri, String body, String token) {
    if (method.equals("GET")) {
      return client
          .get()
          .uri(uri)
          .header("Authorization", "Bearer " + token)
          .exchange()
          .returnResult(String.class);
    }
    return client
        .put()
        .uri(uri)
        .header("Authorization", "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .returnResult(String.class);
  }
}

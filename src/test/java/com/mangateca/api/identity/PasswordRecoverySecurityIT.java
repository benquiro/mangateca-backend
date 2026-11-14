package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import com.mangateca.api.mail.support.RecordingMailSender;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.awaitility.Awaitility;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/** FR-018, SC-003, SC-007: anonimato acotado a las dos rutas, ninguna PII en logs y tiempos indistinguibles. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class PasswordRecoverySecurityIT {

  private static final String REQUESTS = "/api/v1/auth/password-recovery-requests";
  private static final String RESETS = "/api/v1/auth/password-resets";
  private static final Pattern LINK = Pattern.compile("/reset-password#token=([A-Za-z0-9_-]+)");
  private static final int SAMPLES = 100;

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private RecordingMailSender mailSender;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    mailSender.clear();
  }

  @Test
  @DisplayName("FR-018: las dos rutas responden sin token; el resto de rutas protegidas sigue en 401")
  void onlyTheTwoRoutesAreAnonymous() {
    assertThat(post(REQUESTS, "{\"email\":\"nadie-" + UUID.randomUUID() + "@mangateca.test\"}", null))
        .isEqualTo(202);
    assertThat(post(RESETS, "{\"token\":\"" + "A".repeat(43) + "\",\"newPassword\":\"Clave-valida-1\"}", null))
        .isEqualTo(400);
    for (String protectedRoute :
        List.of(
            "/api/v1/users/me",
            "/api/v1/users/me/restock-email-preference",
            "/api/v1/users/me/restock-alerts",
            "/api/v1/auth/me")) {
      assertThat(
              client.get().uri(protectedRoute).exchange().returnResult(String.class).getStatus().value())
          .as(protectedRoute)
          .isEqualTo(401);
    }
    assertThat(
            client
                .put()
                .uri("/api/v1/users/me/restock-email-preference")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"enabled\":false}")
                .exchange()
                .returnResult(String.class)
                .getStatus()
                .value())
        .isEqualTo(401);
  }

  @Test
  @DisplayName("FR-018: con una sesión abierta la solicitud se procesa igual")
  void anOpenSessionDoesNotChangeTheRequest() {
    Session session = identity.registerAndLogin();

    assertThat(post(REQUESTS, "{\"email\":\"" + session.email() + "\"}", session.accessToken()))
        .isEqualTo(202);

    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> !mailSender.messagesTo(session.email()).isEmpty());
  }

  @Test
  @DisplayName("SC-007: ni el token, ni la contraseña, ni los hashes, ni el correo solicitado aparecen en los logs")
  void noSecretOrRequestedEmailInTheLogs(CapturedOutput output) {
    String password = "Clave-secreta-" + UUID.randomUUID();
    String newPassword = "Clave-nueva-" + UUID.randomUUID();
    String email = "privado-" + UUID.randomUUID() + "@mangateca.test";
    String unknown = "desconocido-" + UUID.randomUUID() + "@mangateca.test";
    UUID userId = register(email, password);
    String hash = jdbc.queryForObject("select password_hash from users where id = ?", String.class, userId);

    post(REQUESTS, "{\"email\":\"" + email + "\"}", null);
    post(REQUESTS, "{\"email\":\"" + unknown + "\"}", null);
    Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> !mailSender.messagesTo(email).isEmpty());
    Matcher matcher = LINK.matcher(RecordingMailSender.text(mailSender.messagesTo(email).getFirst()));
    assertThat(matcher.find()).isTrue();
    String token = matcher.group(1);
    String tokenHash = jdbc.queryForObject(
        "select encode(token_hash, 'hex') from password_recovery_tokens where user_id = ?", String.class, userId);
    mailSender.failAlways(true);
    post(RESETS, "{\"token\":\"" + token + "\",\"newPassword\":\"" + newPassword + "\"}", null);
    post(RESETS, "{\"token\":\"" + token + "\",\"newPassword\":\"" + newPassword + "\"}", null);
    post(REQUESTS, "{\"email\":\"" + email + "\"}", null);
    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> output.getAll().contains("\"emailType\":\"PASSWORD_CHANGED\""));

    assertThat(output.getAll())
        .doesNotContain(token)
        .doesNotContain(password)
        .doesNotContain(newPassword)
        .doesNotContain(hash)
        .doesNotContain(tokenHash)
        .doesNotContain(email)
        .doesNotContain(unknown)
        .doesNotContain(RecordingMailSender.FAILURE_MESSAGE)
        .doesNotContain("secret-person@example.org");
  }

  @Test
  @DisplayName("SC-003: la mediana de 100 solicitudes por tipo de cuenta difiere menos de 50 ms")
  void responseTimesDoNotRevealTheAccountType() {
    List<String> registered = new ArrayList<>();
    for (int i = 0; i < SAMPLES; i++) {
      registered.add(insertUser("tiempos-" + UUID.randomUUID() + "@mangateca.test"));
    }
    String blocked = insertUser("bloqueado-" + UUID.randomUUID() + "@mangateca.test");
    jdbc.update("update users set enabled = false where email = ?", blocked);
    String overLimit = insertUser("limite-" + UUID.randomUUID() + "@mangateca.test");
    for (int i = 0; i < 3; i++) {
      post(REQUESTS, "{\"email\":\"" + overLimit + "\"}", null);
    }
    for (int i = 0; i < 20; i++) {
      post(REQUESTS, "{\"email\":\"calentamiento-" + i + "@mangateca.test\"}", null);
    }

    long registeredMedian = median(i -> registered.get(i));
    long unknownMedian = median(i -> "inexistente-" + UUID.randomUUID() + "@mangateca.test");
    long blockedMedian = median(i -> blocked);
    long overLimitMedian = median(i -> overLimit);

    List<Long> medians = List.of(registeredMedian, unknownMedian, blockedMedian, overLimitMedian);
    long spreadMillis =
        Duration.ofNanos(Collections.max(medians) - Collections.min(medians)).toMillis();
    jdbc.update("delete from password_recovery_tokens where user_id in (select id from users where email like '%@mangateca.test')");
    jdbc.update("delete from users where display_name = 'Tiempos' or email like 'bloqueado-%@mangateca.test'");
    assertThat(spreadMillis).as("medianas en ns: %s", medians).isLessThan(50);
  }

  private interface EmailSource {
    String at(int index);
  }

  private long median(EmailSource source) {
    List<Long> durations = new ArrayList<>();
    for (int i = 0; i < SAMPLES; i++) {
      String body = "{\"email\":\"" + source.at(i) + "\"}";
      long start = System.nanoTime();
      post(REQUESTS, body, null);
      durations.add(System.nanoTime() - start);
    }
    Collections.sort(durations);
    return durations.get(SAMPLES / 2);
  }

  private UUID register(String email, String password) {
    var result =
        client
            .post()
            .uri("/api/v1/auth/register")
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                "{\"email\":\"" + email + "\",\"displayName\":\"Privado\",\"password\":\"" + password
                    + "\"}")
            .exchange()
            .returnResult(String.class);
    assertThat(result.getStatus().value()).isEqualTo(201);
    return jdbc.queryForObject("select id from users where email = ?", UUID.class, email);
  }

  private String insertUser(String email) {
    jdbc.update(
        "insert into users (id, email, display_name, password_hash, role, created_at, updated_at)"
            + " values (?, ?, 'Tiempos', '{noop}x', 'CUSTOMER', ?, ?)",
        UUID.randomUUID(),
        email,
        Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)),
        Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)));
    return email;
  }

  private int post(String uri, String body, String bearer) {
    RestTestClient.RequestBodySpec spec = client.post().uri(uri).contentType(MediaType.APPLICATION_JSON);
    if (bearer != null) {
      spec = spec.header("Authorization", "Bearer " + bearer);
    }
    return spec.body(body).exchange().returnResult(String.class).getStatus().value();
  }
}

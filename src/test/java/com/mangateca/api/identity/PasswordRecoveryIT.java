package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.ProblemDetailsAssertions;
import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.mail.support.RecordingMailSender;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** 012 US1 y US2: solicitar y restablecer la contraseña con un token de un solo uso. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({
  TestcontainersConfiguration.class,
  TestSecurityConfiguration.class,
  OrderTestClockConfiguration.class
})
class PasswordRecoveryIT {

  private static final String REQUESTS = "/api/v1/auth/password-recovery-requests";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Pattern LINK = Pattern.compile("/reset-password#token=([A-Za-z0-9_-]+)");

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private RecordingMailSender mailSender;
  @Autowired private MutableClock clock;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    clock.set(Instant.now());
    mailSender.clear();
  }

  // ---------------------------------------------------------------- US1

  @Test
  @DisplayName("US1-1: cuenta habilitada → 202 sin cuerpo, un correo con enlace y solo el SHA-256 en BD")
  void shouldIssueTokenAndSendLinkForAnEnabledAccount() throws Exception {
    Account account = newAccount();

    EntityExchangeResult<String> result = request(account.email());

    assertThat(result.getStatus().value()).isEqualTo(202);
    assertThat(result.getResponseBody()).isNullOrEmpty();
    MimeMessage mail = awaitSingleMailTo(account.email());
    String token = tokenIn(mail);
    assertThat(token).hasSize(43);
    assertThat(mail.getSubject()).isEqualTo("Recupera el acceso a tu cuenta de Mangateca");
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "select token_hash, issued_at, expires_at, used_at, invalidated_at"
                + " from password_recovery_tokens where user_id = ?",
            account.userId());
    assertThat(rows).hasSize(1);
    assertThat((byte[]) rows.getFirst().get("token_hash")).isEqualTo(sha256(token));
    assertThat(((Timestamp) rows.getFirst().get("expires_at")).toInstant())
        .isEqualTo(((Timestamp) rows.getFirst().get("issued_at")).toInstant().plus(Duration.ofMinutes(30)));
    assertThat(rows.getFirst().get("used_at")).isNull();
    assertThat(rows.getFirst().get("invalidated_at")).isNull();
  }

  @Test
  @DisplayName("US1-2 / SC-003: correo sin cuenta → misma respuesta (código, cabeceras, cuerpo) y ningún correo")
  void shouldRespondIdenticallyForAnUnknownAccount() {
    Account account = newAccount();
    String unknownEmail = "nadie-" + UUID.randomUUID() + "@mangateca.test";
    EntityExchangeResult<String> known = request(account.email());
    EntityExchangeResult<String> unknown = request(unknownEmail);

    assertThat(unknown.getStatus()).isEqualTo(known.getStatus());
    assertThat(unknown.getResponseBody()).isEqualTo(known.getResponseBody());
    assertThat(comparableHeaders(unknown)).isEqualTo(comparableHeaders(known));
    awaitSingleMailTo(account.email());
    assertNoMoreThan(account.email(), 1);
    assertNoMail(unknownEmail);
  }

  @Test
  @DisplayName("US1-3 / FR-003: cuenta bloqueada por administrador → misma respuesta, sin token ni correo")
  void shouldIgnoreAnAdministratorBlockedAccount() {
    Account account = newAccount();
    identity.block(account.userId());

    EntityExchangeResult<String> result = request(account.email());

    assertThat(result.getStatus().value()).isEqualTo(202);
    assertThat(result.getResponseBody()).isNullOrEmpty();
    assertNoMail(account.email());
    assertThat(tokenCount(account)).isZero();
  }

  @Test
  @DisplayName("US1-4: cuenta bloqueada temporalmente por intentos fallidos → recibe token y correo")
  void shouldServeATemporarilyLockedAccount() {
    Account account = newAccount();
    identity.lockTemporarily(account.userId());

    EntityExchangeResult<String> result = request(account.email());

    assertThat(result.getStatus().value()).isEqualTo(202);
    awaitSingleMailTo(account.email());
    assertThat(tokenCount(account)).isEqualTo(1);
  }

  @Test
  @DisplayName("US1-5 / FR-005: una segunda solicitud emite un token nuevo e invalida el anterior")
  void shouldReplaceThePreviousToken() throws Exception {
    Account account = newAccount();
    request(account.email());
    String first = tokenIn(awaitMailsTo(account.email(), 1).getFirst());

    request(account.email());
    List<MimeMessage> mails = awaitMailsTo(account.email(), 2);
    String second = tokenIn(mails.get(1).equals(mails.getFirst()) ? mails.getFirst() : latest(mails, first));

    assertThat(second).isNotEqualTo(first);
    assertThat(tokenCount(account)).isEqualTo(2);
    assertThat(
            count(
                "select count(*) from password_recovery_tokens where user_id = ?"
                    + " and used_at is null and invalidated_at is null",
                account.userId()))
        .isEqualTo(1);
    assertThat(
            count(
                "select count(*) from password_recovery_tokens where user_id = ?"
                    + " and token_hash = ? and invalidated_at is not null",
                account.userId(),
                sha256(first)))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("US1-6 / FR-002: «  Cliente@Mangateca.example » identifica la misma cuenta que «cliente@mangateca.example»")
  void shouldNormalizeTheRequestedEmail() {
    String local = "cli-" + UUID.randomUUID();
    UUID userId = identity.register(local + "@mangateca.test", "Norm");

    EntityExchangeResult<String> result =
        client
            .post()
            .uri(REQUESTS)
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"email\":\"  " + local.toUpperCase() + "@Mangateca.TEST \"}")
            .exchange()
            .returnResult(String.class);

    assertThat(result.getStatus().value()).isEqualTo(202);
    awaitSingleMailTo(local + "@mangateca.test");
    assertThat(count("select count(*) from password_recovery_tokens where user_id = ?", userId)).isEqualTo(1);
  }

  @Test
  @DisplayName("US1-7: sin correo, con formato inválido o de más de 254 caracteres → 400, sin correo")
  void shouldRejectInvalidEmails() {
    String tooLong = "a".repeat(250) + "@x.co";
    for (String body :
        List.of(
            "{}",
            "{\"email\":\"\"}",
            "{\"email\":\"no-es-un-correo\"}",
            "{\"email\":\"" + tooLong + "\"}")) {
      EntityExchangeResult<String> result = post(REQUESTS, body);
      assertThat(result.getStatus().value()).as(body).isEqualTo(400);
    }
    assertNoMail();
  }

  @Test
  @DisplayName("US1-8 / FR-007: la 4.ª solicitud de la hora → 202, sin correo, y el token vigente sigue vigente")
  void shouldCapRequestsPerAccountPerHour() {
    Account account = newAccount();
    for (int i = 0; i < 3; i++) {
      assertThat(request(account.email()).getStatus().value()).isEqualTo(202);
    }
    awaitMailsTo(account.email(), 3);
    byte[] live = liveTokenHash(account);

    EntityExchangeResult<String> fourth = request(account.email());

    assertThat(fourth.getStatus().value()).isEqualTo(202);
    assertNoMoreThan(account.email(), 3);
    assertThat(tokenCount(account)).isEqualTo(3);
    assertThat(liveTokenHash(account)).isEqualTo(live);
  }

  @Test
  @DisplayName("FR-019: un campo extra (role) → 400 de validación, sin token ni correo")
  void shouldRejectUnknownFields() {
    Account account = newAccount();

    EntityExchangeResult<String> result =
        post(REQUESTS, "{\"email\":\"" + account.email() + "\",\"role\":\"ADMIN\"}");

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertNoMail(account.email());
    assertThat(tokenCount(account)).isZero();
  }

  @Test
  @DisplayName("Edge case: un fallo del servidor de correo no cambia la respuesta (202) ni deshace el token")
  void shouldStayNeutralWhenMailFails() {
    Account account = newAccount();
    mailSender.failAlways(true);

    EntityExchangeResult<String> result = request(account.email());

    assertThat(result.getStatus().value()).isEqualTo(202);
    assertThat(result.getResponseBody()).isNullOrEmpty();
    assertThat(tokenCount(account)).isEqualTo(1);
  }

  // ---------------------------------------------------------------- US2

  private static final String RESETS = "/api/v1/auth/password-resets";
  private static final String INVALID_TOKEN = "urn:mangateca:problem:invalid-recovery-token";
  private static final String NEW_PASSWORD = "Nueva-clave-2026";

  @Test
  @DisplayName("US2-1 / FR-009, FR-014: 204 sin cuerpo ni cookies; la nueva inicia sesión, la antigua no; token usado")
  void shouldResetThePassword() {
    Account account = newAccount();
    String token = requestToken(account);

    EntityExchangeResult<String> result = reset(token, NEW_PASSWORD);

    assertThat(result.getStatus().value()).isEqualTo(204);
    assertThat(result.getResponseBody()).isNullOrEmpty();
    assertThat(result.getResponseHeaders().get("Set-Cookie")).isNull();
    assertThat(identity.login(account.email(), NEW_PASSWORD).getStatus().value()).isEqualTo(200);
    assertThat(identity.login(account.email(), IdentityTestClient.PASSWORD).getStatus().value())
        .isEqualTo(401);
    assertThat(
            count(
                "select count(*) from password_recovery_tokens where user_id = ? and used_at is not null",
                account.userId()))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("US2-2 / FR-010: un token ya usado → 400 invalid-recovery-token")
  void shouldRejectAUsedToken() {
    Account account = newAccount();
    String token = requestToken(account);
    assertThat(reset(token, NEW_PASSWORD).getStatus().value()).isEqualTo(204);

    EntityExchangeResult<String> again = reset(token, "Otra-clave-2026");

    assertGenericTokenError(again);
    assertThat(identity.login(account.email(), NEW_PASSWORD).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("US2-3 / FR-004: pasados 30 minutos el token expira con el mismo error")
  void shouldRejectAnExpiredToken() {
    Account account = newAccount();
    String token = requestToken(account);
    clock.advance(Duration.ofMinutes(30));

    assertGenericTokenError(reset(token, NEW_PASSWORD));
    assertThat(identity.login(account.email(), IdentityTestClient.PASSWORD).getStatus().value())
        .isEqualTo(200);
  }

  @Test
  @DisplayName("US2-4 / FR-010: desconocido, 42/44 caracteres, vacío, fuera de Base64 URL o reemplazado → mismo error")
  void shouldGiveTheSameErrorForEveryInvalidToken() {
    Account account = newAccount();
    String replaced = requestToken(account);
    String current = requestToken(account);
    String valid43 = "A".repeat(43);
    EntityExchangeResult<String> reference = reset(valid43, NEW_PASSWORD);
    assertGenericTokenError(reference);

    for (String candidate :
        List.of(
            "",
            "A".repeat(42),
            "A".repeat(44),
            "!".repeat(43),
            "a b".repeat(15),
            replaced,
            current.substring(0, 42) + (current.endsWith("A") ? "B" : "A"))) {
      EntityExchangeResult<String> result = reset(candidate, NEW_PASSWORD);
      assertGenericTokenError(result);
      assertThat(withoutRequestId(result.getResponseBody()))
          .as("cuerpo idéntico para «%s»", candidate)
          .isEqualTo(withoutRequestId(reference.getResponseBody()));
    }
    assertThat(identity.login(account.email(), IdentityTestClient.PASSWORD).getStatus().value())
        .isEqualTo(200);
  }

  @Test
  @DisplayName("US2-5 / FR-011: contraseña de 7 o 65 caracteres → 400 de validación y el token sigue vigente")
  void shouldKeepTheTokenWhenThePasswordIsInvalid() {
    Account account = newAccount();
    String token = requestToken(account);

    for (String password : List.of("a".repeat(7), "a".repeat(65))) {
      EntityExchangeResult<String> result = reset(token, password);
      assertThat(result.getStatus().value()).isEqualTo(400);
      assertThat(typeOf(result)).isNotEqualTo(INVALID_TOKEN);
    }
    assertThat(
            count(
                "select count(*) from password_recovery_tokens where user_id = ?"
                    + " and used_at is null and invalidated_at is null",
                account.userId()))
        .isEqualTo(1);
    assertThat(reset(token, NEW_PASSWORD).getStatus().value()).isEqualTo(204);
  }

  @Test
  @DisplayName("US2-6 / FR-010: cuenta bloqueada por administrador tras emitir → error genérico y contraseña intacta")
  void shouldRejectWhenTheAccountWasBlockedAfterIssuing() {
    Account account = newAccount();
    String token = requestToken(account);
    String hashBefore = passwordHash(account);
    identity.block(account.userId());

    assertGenericTokenError(reset(token, NEW_PASSWORD));
    assertThat(passwordHash(account)).isEqualTo(hashBefore);
  }

  @Test
  @DisplayName("US2-7 / FR-012: cuenta bloqueada temporalmente → tras restablecer inicia sesión de inmediato")
  void shouldLiftTheTemporaryLockOnReset() {
    Account account = newAccount();
    identity.lockTemporarily(account.userId());
    assertThat(
            count(
                "select count(*) from users where id = ? and locked_until is not null",
                account.userId()))
        .isEqualTo(1);
    String token = requestToken(account);

    assertThat(reset(token, NEW_PASSWORD).getStatus().value()).isEqualTo(204);

    assertThat(
            count(
                "select count(*) from users where id = ? and locked_until is null"
                    + " and failed_login_attempts = 0",
                account.userId()))
        .isEqualTo(1);
    assertThat(identity.login(account.email(), NEW_PASSWORD).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("US2-8 / US2-9 / FR-020: avisa de la contraseña cambiada, sin enlace ni token")
  void shouldSendThePasswordChangedNotice() throws Exception {
    Account account = newAccount();
    String token = requestToken(account);
    mailSender.clear();

    assertThat(reset(token, NEW_PASSWORD).getStatus().value()).isEqualTo(204);

    MimeMessage notice = awaitSingleMailTo(account.email());
    assertThat(notice.getSubject()).isEqualTo("Tu contraseña de Mangateca ha cambiado");
    String text = RecordingMailSender.text(notice);
    String html = RecordingMailSender.html(notice);
    assertThat(text + html).doesNotContain(token).doesNotContain("reset-password").doesNotContain("http");
  }

  @Test
  @DisplayName("FR-011: una contraseña nueva igual a la actual también restablece (204)")
  void shouldAcceptThePasswordEqualToTheCurrentOne() {
    Account account = newAccount();
    String token = requestToken(account);

    assertThat(reset(token, IdentityTestClient.PASSWORD).getStatus().value()).isEqualTo(204);

    assertThat(identity.login(account.email(), IdentityTestClient.PASSWORD).getStatus().value())
        .isEqualTo(200);
  }

  @Test
  @DisplayName("FR-019: un campo extra (userId) → 400 de validación, sin efectos")
  void shouldRejectUnknownFieldsOnReset() {
    Account account = newAccount();
    String token = requestToken(account);
    String hashBefore = passwordHash(account);

    EntityExchangeResult<String> result =
        post(
            RESETS,
            "{\"token\":\"" + token + "\",\"newPassword\":\"" + NEW_PASSWORD + "\",\"userId\":\""
                + UUID.randomUUID() + "\"}");

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(typeOf(result)).isNotEqualTo(INVALID_TOKEN);
    assertThat(passwordHash(account)).isEqualTo(hashBefore);
    assertThat(reset(token, NEW_PASSWORD).getStatus().value()).isEqualTo(204);
  }

  @Test
  @DisplayName("FR-023: un fallo del correo de contraseña cambiada no deshace el restablecimiento")
  void shouldResetEvenWhenTheNoticeFails() {
    Account account = newAccount();
    String token = requestToken(account);
    mailSender.failAlways(true);

    EntityExchangeResult<String> result = reset(token, NEW_PASSWORD);

    assertThat(result.getStatus().value()).isEqualTo(204);
    assertThat(identity.login(account.email(), NEW_PASSWORD).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("Sin token o sin contraseña → 400 de validación")
  void shouldValidateMissingFields() {
    assertThat(post(RESETS, "{\"newPassword\":\"" + NEW_PASSWORD + "\"}").getStatus().value())
        .isEqualTo(400);
    assertThat(post(RESETS, "{\"token\":\"" + "A".repeat(43) + "\"}").getStatus().value())
        .isEqualTo(400);
  }

  // ---------------------------------------------------------------- soporte

  private record Account(UUID userId, String email) {}

  private Account newAccount() {
    String email = "rec-" + UUID.randomUUID() + "@mangateca.test";
    return new Account(identity.register(email, "Recovery"), email);
  }

  /** Solicita la recuperación y devuelve el token del enlace del correo recibido. */
  private String requestToken(Account account) {
    mailSender.clear();
    assertThat(request(account.email()).getStatus().value()).isEqualTo(202);
    String token = tokenIn(awaitSingleMailTo(account.email()));
    mailSender.clear();
    return token;
  }

  private EntityExchangeResult<String> reset(String token, String newPassword) {
    return post(RESETS, "{\"token\":\"" + token + "\",\"newPassword\":\"" + newPassword + "\"}");
  }

  private static void assertGenericTokenError(EntityExchangeResult<String> result) {
    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(typeOf(result)).isEqualTo(INVALID_TOKEN);
  }

  private static String typeOf(EntityExchangeResult<String> result) {
    return MAPPER.readTree(result.getResponseBody()).path("type").asString();
  }

  private static String withoutRequestId(String body) {
    return ProblemDetailsAssertions.withoutRequestId(body);
  }

  private String passwordHash(Account account) {
    return jdbc.queryForObject(
        "select password_hash from users where id = ?", String.class, account.userId());
  }

  private EntityExchangeResult<String> request(String email) {
    return post(REQUESTS, "{\"email\":\"" + email + "\"}");
  }

  private EntityExchangeResult<String> post(String uri, String body) {
    return client
        .post()
        .uri(uri)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .returnResult(String.class);
  }

  private static Set<String> comparableHeaders(EntityExchangeResult<String> result) {
    Set<String> names = new HashSet<>(result.getResponseHeaders().headerNames());
    names.removeIf(name -> name.equalsIgnoreCase("Date") || name.equalsIgnoreCase("X-Request-Id"));
    return names;
  }

  private MimeMessage awaitSingleMailTo(String recipient) {
    List<MimeMessage> mails = awaitMailsTo(recipient, 1);
    assertThat(mails).hasSize(1);
    return mails.getFirst();
  }

  private List<MimeMessage> awaitMailsTo(String recipient, int count) {
    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> mailSender.messagesTo(recipient).size() >= count);
    return mailSender.messagesTo(recipient);
  }

  /** Sin destinatario concreto no hay a quién acotar: cuenta los correos de todo el emisor (solo para 400 sin cuenta). */
  private void assertNoMail() {
    Awaitility.await()
        .during(Duration.ofMillis(400))
        .atMost(Duration.ofSeconds(5))
        .until(() -> mailSender.messages().isEmpty());
  }

  /**
   * Espera un instante y comprueba que no se envió ningún correo a {@code recipient} (los envíos son asíncronos).
   * Se acota al destinatario porque el emisor es compartido y un correo tardío de otra prueba no es de esta.
   */
  private void assertNoMail(String recipient) {
    assertNoMoreThan(recipient, 0);
  }

  private void assertNoMoreThan(String recipient, int expected) {
    Awaitility.await()
        .during(Duration.ofMillis(400))
        .atMost(Duration.ofSeconds(5))
        .until(() -> mailSender.messagesTo(recipient).size() <= expected);
  }

  private static String tokenIn(MimeMessage mail) {
    Matcher matcher = LINK.matcher(RecordingMailSender.text(mail));
    assertThat(matcher.find()).as("enlace de restablecimiento en el correo").isTrue();
    return matcher.group(1);
  }

  /** Correo cuyo token no es {@code known}: el de la última solicitud. */
  private static MimeMessage latest(List<MimeMessage> mails, String known) {
    return mails.stream().filter(m -> !tokenIn(m).equals(known)).findFirst().orElseThrow();
  }

  private int tokenCount(Account account) {
    return count("select count(*) from password_recovery_tokens where user_id = ?", account.userId());
  }

  private byte[] liveTokenHash(Account account) {
    return jdbc.queryForObject(
        "select token_hash from password_recovery_tokens where user_id = ?"
            + " and used_at is null and invalidated_at is null",
        byte[].class,
        account.userId());
  }

  private int count(String sql, Object... args) {
    Integer value = jdbc.queryForObject(sql, Integer.class, args);
    assertThat(value).isNotNull();
    return value;
  }

  private static byte[] sha256(String value) throws Exception {
    return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
  }
}

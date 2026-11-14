package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.mail.support.RecordingMailSender;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/** FR-013 y edge cases: el token es de un solo uso y nunca hay dos vigentes, aunque las peticiones coincidan. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class PasswordRecoveryConcurrencyIT {

  private static final Pattern LINK = Pattern.compile("/reset-password#token=([A-Za-z0-9_-]+)");

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private RecordingMailSender mailSender;

  @RepeatedTest(5)
  @DisplayName("FR-013: dos restablecimientos simultáneos con el mismo token → un 204 y un 400 genérico")
  void onlyOneResetConsumesTheToken() throws Exception {
    IdentityTestClient identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    String email = "conc-" + UUID.randomUUID() + "@mangateca.test";
    identity.register(email, "Concurrent");
    mailSender.clear();
    status("/api/v1/auth/password-recovery-requests", "{\"email\":\"" + email + "\"}");
    Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> !mailSender.messagesTo(email).isEmpty());
    Matcher matcher = LINK.matcher(RecordingMailSender.text(mailSender.messagesTo(email).getFirst()));
    assertThat(matcher.find()).isTrue();
    String token = matcher.group(1);

    List<Integer> statuses =
        runConcurrently(
            2,
            attempt ->
                status(
                    "/api/v1/auth/password-resets",
                    "{\"token\":\"" + token + "\",\"newPassword\":\"Clave-concurrente-" + attempt + "\"}"));

    assertThat(statuses).containsExactlyInAnyOrder(204, 400);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from password_recovery_tokens t join users u on u.id = t.user_id"
                    + " where u.email = ? and t.used_at is not null",
                Integer.class,
                email))
        .isEqualTo(1);
  }

  @RepeatedTest(5)
  @DisplayName("Edge case: solicitudes simultáneas de la misma cuenta → todas 202 y como máximo un token vigente")
  void atMostOneLiveTokenUnderConcurrentRequests() throws Exception {
    IdentityTestClient identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    String email = "conc-" + UUID.randomUUID() + "@mangateca.test";
    UUID userId = identity.register(email, "Concurrent");

    List<Integer> statuses =
        runConcurrently(
            5, attempt -> status("/api/v1/auth/password-recovery-requests", "{\"email\":\"" + email + "\"}"));

    assertThat(statuses).containsOnly(202);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from password_recovery_tokens where user_id = ?"
                    + " and used_at is null and invalidated_at is null",
                Integer.class,
                userId))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from password_recovery_tokens where user_id = ?", Integer.class, userId))
        .isBetween(1, 3);
  }

  private interface Call {
    int run(int attempt);
  }

  private static List<Integer> runConcurrently(int threads, Call call) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      List<Future<Integer>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        int attempt = i;
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.run(attempt);
                }));
      }
      start.countDown();
      List<Integer> results = new ArrayList<>();
      for (Future<Integer> future : futures) {
        results.add(future.get());
      }
      return results;
    }
  }

  private int status(String uri, String body) {
    return client
        .post()
        .uri(uri)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .returnResult(String.class)
        .getStatus()
        .value();
  }
}

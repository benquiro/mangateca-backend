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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

/**
 * R5: los PATCH del perfil y los inicios de sesion fallidos se serializan sobre la fila del
 * usuario; ninguno pisa los cambios del otro.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class ProfileConcurrencyIT {

  private static final int EACH = 5;

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;

  @RepeatedTest(10)
  @DisplayName("Edge Cases / R5: 5 logins fallidos y 5 PATCH simultaneos conservan el bloqueo y un nombre completo")
  void shouldNotLoseLockoutOrMixProfileUnderConcurrency() throws Exception {
    IdentityTestClient identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    Session session = identity.registerAndLogin();
    List<String> names = new ArrayList<>();
    for (int i = 0; i < EACH; i++) {
      names.add("Nombre " + i);
    }
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Integer>> logins = new ArrayList<>();
    List<Future<Integer>> patches = new ArrayList<>();
    try (ExecutorService pool = Executors.newFixedThreadPool(EACH * 2)) {
      for (int i = 0; i < EACH; i++) {
        String name = names.get(i);
        logins.add(
            pool.submit(
                () -> {
                  start.await();
                  return identity.login(session.email(), "Wrong-pass-999").getStatus().value();
                }));
        patches.add(
            pool.submit(
                () -> {
                  start.await();
                  return client
                      .patch()
                      .uri("/api/v1/users/me")
                      .header("Authorization", "Bearer " + session.accessToken())
                      .contentType(MediaType.APPLICATION_JSON)
                      .body("{\"displayName\":\"" + name + "\",\"phone\":\"+5691234567" + name.charAt(7) + "\"}")
                      .exchange()
                      .returnResult(String.class)
                      .getStatus()
                      .value();
                }));
      }
      start.countDown();
      for (Future<Integer> login : logins) {
        assertThat(login.get(30, TimeUnit.SECONDS)).isEqualTo(401);
      }
      for (Future<Integer> patch : patches) {
        assertThat(patch.get(30, TimeUnit.SECONDS)).isEqualTo(200);
      }
    }

    Map<String, Object> row =
        jdbc.queryForMap(
            "select failed_login_attempts, locked_until, display_name, phone from users where id = ?",
            session.userId());
    assertThat(row.get("failed_login_attempts")).isEqualTo(EACH);
    assertThat(row.get("locked_until")).isNotNull();
    String displayName = (String) row.get("display_name");
    assertThat(names).contains(displayName);
    assertThat(row.get("phone")).isEqualTo("+5691234567" + displayName.charAt(7));
  }
}

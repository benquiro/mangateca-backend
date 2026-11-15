package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FR-018 / SC-005: una renovacion que coincide con el cambio de contrasena no deja ninguna sesion
 * viva. La rotacion y el cambio se serializan sobre la fila del usuario.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class PasswordChangeConcurrencyIT {

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;

  @RepeatedTest(10)
  @DisplayName("FR-018 / SC-005: renovaciones en bucle durante el cambio de contrasena → ningun refresh token vigente")
  void shouldRevokeEverySessionWhenRefreshRacesPasswordChange() throws Exception {
    IdentityTestClient identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    Session session = identity.registerAndLogin();
    AtomicBoolean changed = new AtomicBoolean(false);
    CountDownLatch start = new CountDownLatch(1);

    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      Future<Integer> refresher =
          pool.submit(
              () -> {
                start.await();
                String cookie = session.refreshCookie();
                int rotations = 0;
                while (!changed.get()) {
                  EntityExchangeResult<String> result = identity.refresh(cookie);
                  int status = result.getStatus().value();
                  if (status != 200) {
                    // tras el cambio la sesion ya revocada responde 401; otro estado es un fallo
                    assertThat(status).isEqualTo(401);
                    break;
                  }
                  cookie = IdentityTestClient.refreshCookieValue(result);
                  rotations++;
                }
                return rotations;
              });
      Future<Integer> change =
          pool.submit(
              () -> {
                start.await();
                try {
                  return client
                      .put()
                      .uri("/api/v1/users/me/password")
                      .header("Authorization", "Bearer " + session.accessToken())
                      .contentType(MediaType.APPLICATION_JSON)
                      .body(
                          "{\"currentPassword\":\""
                              + IdentityTestClient.PASSWORD
                              + "\",\"newPassword\":\"Otra-clave-456\"}")
                      .exchange()
                      .returnResult(String.class)
                      .getStatus()
                      .value();
                } finally {
                  changed.set(true);
                }
              });
      start.countDown();
      try {
        assertThat(change.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        refresher.get(30, TimeUnit.SECONDS);
      } finally {
        pool.shutdownNow();
      }
    }

    Integer active =
        jdbc.queryForObject(
            "select count(*) from refresh_tokens where user_id = ? and revoked_at is null",
            Integer.class,
            session.userId());
    assertThat(active).isZero();
  }
}

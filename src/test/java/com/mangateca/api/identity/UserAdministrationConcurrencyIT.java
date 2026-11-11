package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class UserAdministrationConcurrencyIT {

  private static final int ROUNDS = 10;
  private static final String USERS = "/api/v1/admin/users/";

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  @Test
  @DisplayName("US2-7 / FR-015 / SC-004: dos administradores unicos que se bloquean a la vez dejan exactamente uno habilitado")
  void shouldLeaveExactlyOneEnabledAdminWhenTwoAdminsBlockEachOther() throws Exception {
    IdentityTestClient identity = new IdentityTestClient(client, userRepository, transactionTemplate);
    Session a = identity.registerAdminAndLogin();
    Session b = identity.registerAdminAndLogin();
    identity.blockOtherEnabledAdmins(a.userId(), b.userId());
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < ROUNDS; round++) {
        CountDownLatch start = new CountDownLatch(1);
        Future<Integer> aBlocksB = pool.submit(blockTask(start, a, b.userId()));
        Future<Integer> bBlocksA = pool.submit(blockTask(start, b, a.userId()));
        start.countDown();
        List<Integer> statuses = List.of(aBlocksB.get(), bBlocksA.get());

        assertThat(statuses).as("round %d", round).containsOnlyOnce(200);
        assertThat(statuses).as("round %d", round).doesNotContain(500);
        assertThat(enabledAdminsAmong(a.userId(), b.userId())).as("round %d", round).isEqualTo(1);

        identity.unblock(a.userId());
        identity.unblock(b.userId());
        a = identity.session(a.userId(), a.email(), a.password());
        b = identity.session(b.userId(), b.email(), b.password());
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private Callable<Integer> blockTask(CountDownLatch start, Session actor, UUID target) {
    return () -> {
      start.await();
      return client
          .put()
          .uri(USERS + target + "/status")
          .header("Authorization", "Bearer " + actor.accessToken())
          .contentType(MediaType.APPLICATION_JSON)
          .body("{\"status\":\"BLOCKED\"}")
          .exchange()
          .returnResult(String.class)
          .getStatus()
          .value();
    };
  }

  private long enabledAdminsAmong(UUID first, UUID second) {
    return userRepository.findAllById(List.of(first, second)).stream()
        .filter(user -> user.isEnabledAdmin())
        .count();
  }
}

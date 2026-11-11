package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * SC-004 / R5 / R6: las operaciones simultaneas de un mismo usuario sobre su libreta se serializan
 * sobre su fila; el limite de 10 y la predeterminada unica se mantienen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class AddressConcurrencyIT {

  private static final String ADDRESSES = "/api/v1/users/me/addresses";
  private static final String DEFAULT_ADDRESS = "/api/v1/users/me/default-address";
  private static final String BODY =
      "{\"recipient\":\"Ana\",\"phone\":\"+56912345678\",\"street\":\"Calle 1\","
          + "\"commune\":\"Providencia\",\"region\":\"RM\",\"makeDefault\":false}";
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

  @RepeatedTest(10)
  @DisplayName("FR-008 / SC-004: con 9 direcciones, 2 POST simultaneos dan un 201 y un 409, y quedan 10")
  void shouldKeepLimitUnderConcurrentCreates() throws Exception {
    Session session = identity.registerAndLogin();
    createMany(session, 9);

    List<Integer> statuses =
        concurrently(
            () -> request("POST", ADDRESSES, session, BODY),
            () -> request("POST", ADDRESSES, session, BODY));

    assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    assertThat(count(session.userId())).isEqualTo(10);
  }

  @RepeatedTest(10)
  @DisplayName("FR-010 / SC-004: 2 PUT /default-address simultaneos a direcciones distintas dejan una predeterminada")
  void shouldKeepSingleDefaultUnderConcurrentMarks() throws Exception {
    Session session = identity.registerAndLogin();
    List<UUID> ids = createMany(session, 3);

    List<Integer> statuses =
        concurrently(
            () -> request("PUT", DEFAULT_ADDRESS, session, defaultBody(ids.get(1))),
            () -> request("PUT", DEFAULT_ADDRESS, session, defaultBody(ids.get(2))));

    assertThat(statuses).containsExactly(200, 200);
    assertThat(defaults(session.userId())).isEqualTo(1);
  }

  @RepeatedTest(10)
  @DisplayName("FR-009 / SC-004: un PUT y un DELETE simultaneos de la predeterminada dejan una predeterminada")
  void shouldKeepSingleDefaultUnderUpdateAndDelete() throws Exception {
    Session session = identity.registerAndLogin();
    List<UUID> ids = createMany(session, 3);
    UUID defaultId = ids.getFirst();
    String update = BODY.replace("\"makeDefault\":false", "\"makeDefault\":true");

    List<Integer> statuses =
        concurrently(
            () -> request("PUT", ADDRESSES + "/" + ids.get(1), session, update),
            () -> request("DELETE", ADDRESSES + "/" + defaultId, session, null));

    assertThat(statuses).containsExactly(200, 204);
    assertThat(defaults(session.userId())).isEqualTo(1);
  }

  private List<UUID> createMany(Session session, int count) {
    List<UUID> ids = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      EntityExchangeResult<String> result = exchange("POST", ADDRESSES, session, BODY);
      assertThat(result.getStatus().value()).isEqualTo(201);
      ids.add(UUID.fromString(MAPPER.readTree(result.getResponseBody()).path("id").asString()));
    }
    return ids;
  }

  /** Lanza ambas peticiones a la vez y devuelve sus estados en el orden de los argumentos. */
  private static List<Integer> concurrently(Callable<Integer> first, Callable<Integer> second)
      throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Integer> statuses = new ArrayList<>();
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Future<Integer>> futures = new ArrayList<>();
      for (Callable<Integer> call : List.of(first, second)) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      for (Future<Integer> future : futures) {
        statuses.add(future.get(30, TimeUnit.SECONDS));
      }
    }
    return statuses;
  }

  private static String defaultBody(UUID id) {
    return "{\"addressId\":\"" + id + "\"}";
  }

  private int request(String method, String uri, Session session, @Nullable String body) {
    return exchange(method, uri, session, body).getStatus().value();
  }

  private EntityExchangeResult<String> exchange(
      String method, String uri, Session session, @Nullable String body) {
    RestTestClient.RequestBodySpec spec =
        client
            .method(HttpMethod.valueOf(method))
            .uri(uri)
            .header("Authorization", "Bearer " + session.accessToken());
    RestTestClient.RequestHeadersSpec<?> ready =
        body == null ? spec : spec.contentType(MediaType.APPLICATION_JSON).body(body);
    return ready.exchange().returnResult(String.class);
  }

  private int count(UUID userId) {
    Integer count =
        jdbc.queryForObject(
            "select count(*) from shipping_addresses where user_id = ?", Integer.class, userId);
    return count == null ? 0 : count;
  }

  private int defaults(UUID userId) {
    Integer count =
        jdbc.queryForObject(
            "select count(*) from shipping_addresses where user_id = ? and is_default",
            Integer.class,
            userId);
    return count == null ? 0 : count;
  }
}

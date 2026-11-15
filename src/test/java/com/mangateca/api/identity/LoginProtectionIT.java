package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.support.TwoInstances;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Verifies H10 (bcrypt outside FOR UPDATE lock) and H11 (per-(emailHash, clientIp) throttling + generous global lock).
 */
class LoginProtectionIT {

  private static final String LOGIN_PATH = "/api/v1/auth/login";
  private static final String REGISTER_PATH = "/api/v1/auth/register";
  private static final String VALID_PASSWORD = "S3cret-pass-123";
  private static final String WRONG_PASSWORD = "Wrong-pass-999";

  @Nested
  @Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
  @SpringBootTest
  @AutoConfigureMockMvc
  @TestPropertySource(
      properties = {
        "spring.datasource.hikari.maximum-pool-size=3",
        "mangateca.rate-limit.auth-requests-per-minute=100000"
      })
  class SingleInstance {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("H11: 5 failed attempts from attacker IP block attacker IP (429) while legit IP still logs in 200")
    void shouldProtectPairWithoutLockingLegitimateOrigin() throws Exception {
      String email = registerCustomer();
      String attackerIp = "198.51.100.10";
      String legitIp = "203.0.113.20";

      for (int i = 0; i < 5; i++) {
        assertThat(login(attackerIp, email, WRONG_PASSWORD).getStatus()).isEqualTo(401);
      }

      MockHttpServletResponse blocked = login(attackerIp, email, VALID_PASSWORD);
      assertThat(blocked.getStatus()).isEqualTo(429);
      assertThat(Long.parseLong(blocked.getHeader(HttpHeaders.RETRY_AFTER))).isPositive();

      MockHttpServletResponse legit = login(legitIp, email, VALID_PASSWORD);
      assertThat(legit.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("H11: unknown and known emails behave identically to prevent account enumeration")
    void shouldRespondIdenticallyForUnknownEmail() throws Exception {
      String attackerIp = "198.51.100.11";
      String unknownEmail = "missing-" + UUID.randomUUID() + "@mangateca.example";

      for (int i = 0; i < 5; i++) {
        assertThat(login(attackerIp, unknownEmail, WRONG_PASSWORD).getStatus()).isEqualTo(401);
      }

      MockHttpServletResponse blocked = login(attackerIp, unknownEmail, VALID_PASSWORD);
      assertThat(blocked.getStatus()).isEqualTo(429);
      assertThat(Long.parseLong(blocked.getHeader(HttpHeaders.RETRY_AFTER))).isPositive();
    }

    @Test
    @DisplayName("H11: generous global lockout still locks account after 20 distributed failed logins across IPs")
    void shouldLockAccountGloballyAtTwentyDistributedFailures() throws Exception {
      String email = registerCustomer();

      for (int attempt = 0; attempt < 20; attempt++) {
        String ip = "198.51.101." + (attempt / 4 + 1);
        assertThat(login(ip, email, WRONG_PASSWORD).getStatus()).isEqualTo(401);
      }

      Map<String, Object> row =
          jdbc.queryForMap(
              "SELECT failed_login_attempts, locked_until FROM users WHERE lower(email) = lower(?)",
              email);
      assertThat(row.get("failed_login_attempts")).isEqualTo(20);
      assertThat(row.get("locked_until")).isNotNull();
      assertThat(login("203.0.113.99", email, VALID_PASSWORD).getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("H10: 12 concurrent failed logins on same account do not stall Hikari pool=3 and preserve exact counter")
    void shouldNotExhaustPoolUnderConcurrentFailedLoginsOnSameEmail() throws Exception {
      String email = registerCustomer();
      int workers = 12;
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Integer>> futures = new ArrayList<>();

      try (ExecutorService pool = Executors.newFixedThreadPool(workers)) {
        for (int i = 0; i < workers; i++) {
          String ip = "198.51.102." + (i + 1);
          futures.add(
              pool.submit(
                  () -> {
                    start.await();
                    return login(ip, email, WRONG_PASSWORD).getStatus();
                  }));
        }
        start.countDown();
        for (Future<Integer> future : futures) {
          assertThat(future.get(30, TimeUnit.SECONDS)).isEqualTo(401);
        }
      }

      Integer failed =
          jdbc.queryForObject(
              "SELECT failed_login_attempts FROM users WHERE lower(email) = lower(?)",
              Integer.class,
              email);
      assertThat(failed).isEqualTo(workers);
    }

    private String registerCustomer() throws Exception {
      String email = "protect-" + UUID.randomUUID() + "@mangateca.example";
      MockHttpServletResponse res =
          mvc.perform(
                  post(REGISTER_PATH)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          "{\"email\":\""
                              + email
                              + "\",\"displayName\":\"Test User\",\"password\":\""
                              + VALID_PASSWORD
                              + "\"}"))
              .andReturn()
              .getResponse();
      assertThat(res.getStatus()).isEqualTo(201);
      return email;
    }

    private MockHttpServletResponse login(String ip, String email, String password) throws Exception {
      return mvc.perform(
              post(LOGIN_PATH)
                  .with(
                      req -> {
                        req.setRemoteAddr(ip);
                        return req;
                      })
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
          .andReturn()
          .getResponse();
    }
  }

  @Nested
  class MultiInstance {

    @TempDir Path tempDir;

    @Test
    @DisplayName("H11: (emailHash, clientIp) limit is shared in Redis across instances without plaintext PII keys")
    void shouldShareEmailIpFailureWindowAcrossInstancesWithHashedKeys() throws Exception {
      Map<String, Object> props =
          Map.of(
              "mangateca.rate-limit.auth-requests-per-minute", "100",
              "server.forward-headers-strategy", "native",
              "server.tomcat.remoteip.internal-proxies",
                  "127\\.0\\.0\\.1|::1|0:0:0:0:0:0:0:1");
      try (TwoInstances two = TwoInstances.launch(tempDir, props)) {
        HttpClient http = HttpClient.newHttpClient();
        String email = "victim-" + UUID.randomUUID() + "@mangateca.example";
        HttpResponse<Void> reg =
            http.send(
                HttpRequest.newBuilder(URI.create(two.baseUrlA() + REGISTER_PATH))
                    .header("Content-Type", "application/json")
                    .header("X-Forwarded-For", "198.51.100.1")
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            "{\"email\":\""
                                + email
                                + "\",\"displayName\":\"Victim\",\"password\":\""
                                + VALID_PASSWORD
                                + "\"}"))
                    .build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(reg.statusCode()).isEqualTo(201);

        String attackerIp = "198.51.100.77";
        for (int i = 0; i < 5; i++) {
          String base = (i % 2 == 0) ? two.baseUrlA() : two.baseUrlB();
          HttpResponse<Void> res = postLogin(http, base, attackerIp, email, WRONG_PASSWORD);
          assertThat(res.statusCode()).isEqualTo(401);
        }

        HttpResponse<Void> blocked = postLogin(http, two.baseUrlB(), attackerIp, email, VALID_PASSWORD);
        assertThat(blocked.statusCode()).isEqualTo(429);

        HttpResponse<Void> legit = postLogin(http, two.baseUrlA(), "203.0.113.88", email, VALID_PASSWORD);
        assertThat(legit.statusCode()).isEqualTo(200);

        StringRedisTemplate redis = two.a().getBean(StringRedisTemplate.class);
        Set<String> keys = redis.keys("mangateca:ratelimit:*");
        assertThat(keys).isNotEmpty();
        assertThat(keys)
            .allSatisfy(key -> assertThat(key).doesNotContain(email).doesNotContain(attackerIp));
      }
    }

    private HttpResponse<Void> postLogin(
        HttpClient http, String baseUrl, String clientIp, String email, String password)
        throws Exception {
      return http.send(
          HttpRequest.newBuilder(URI.create(baseUrl + LOGIN_PATH))
              .header("Content-Type", "application/json")
              .header("X-Forwarded-For", clientIp)
              .POST(
                  HttpRequest.BodyPublishers.ofString(
                      "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
              .build(),
          HttpResponse.BodyHandlers.discarding());
    }
  }
}

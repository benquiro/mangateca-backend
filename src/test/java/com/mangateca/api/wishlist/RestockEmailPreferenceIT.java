package com.mangateca.api.wishlist;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.wishlist.support.WishlistTestData;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

/** 012 US4-5, FR-028, FR-019: preferencia por cliente del correo de reposición. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class RestockEmailPreferenceIT {

  private static final String URI = "/api/v1/users/me/restock-email-preference";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private RestTestClient client;
  @Autowired private TestTokens tokens;
  @Autowired private WishlistTestData wishlist;
  @Autowired private JdbcClient jdbc;

  private UUID ana;
  private UUID bruno;
  private UUID admin;

  @BeforeEach
  void setUp() {
    wishlist.clear();
    ana = wishlist.customer("ana@example.com");
    bruno = wishlist.customer("bruno@example.com");
    admin = wishlist.admin("admin@example.com");
  }

  @AfterEach
  void tearDown() {
    wishlist.clear();
  }

  @Test
  @DisplayName("GET sin fila → {\"enabled\": true}")
  void defaultsToEnabled() {
    EntityExchangeResult<String> result = get(customerToken(ana));

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(enabled(result)).isTrue();
  }

  @Test
  @DisplayName("PUT false → 200 {\"enabled\": false} y GET lo refleja")
  void disablesTheEmails() {
    EntityExchangeResult<String> put = put("{\"enabled\":false}", customerToken(ana));

    assertThat(put.getStatus().value()).isEqualTo(200);
    assertThat(enabled(put)).isFalse();
    assertThat(enabled(get(customerToken(ana)))).isFalse();
  }

  @Test
  @DisplayName("PUT del valor actual → 200 sin cambiar updated_at")
  void putOfTheCurrentValueChangesNothing() {
    put("{\"enabled\":false}", customerToken(ana));
    Instant first = updatedAt(ana);

    EntityExchangeResult<String> again = put("{\"enabled\":false}", customerToken(ana));

    assertThat(again.getStatus().value()).isEqualTo(200);
    assertThat(enabled(again)).isFalse();
    assertThat(updatedAt(ana)).isEqualTo(first);
  }

  @Test
  @DisplayName("Reactivar vuelve a {\"enabled\": true}")
  void reEnables() {
    put("{\"enabled\":false}", customerToken(ana));

    EntityExchangeResult<String> result = put("{\"enabled\":true}", customerToken(ana));

    assertThat(enabled(result)).isTrue();
    assertThat(enabled(get(customerToken(ana)))).isTrue();
  }

  @Test
  @DisplayName("Cada cliente lee y cambia solo la suya")
  void eachCustomerOwnsTheirPreference() {
    put("{\"enabled\":false}", customerToken(ana));

    assertThat(enabled(get(customerToken(ana)))).isFalse();
    assertThat(enabled(get(customerToken(bruno)))).isTrue();
  }

  @Test
  @DisplayName("Sin token → 401; ADMIN → 403")
  void requiresACustomer() {
    assertThat(get(null).getStatus().value()).isEqualTo(401);
    assertThat(put("{\"enabled\":false}", null).getStatus().value()).isEqualTo(401);
    String adminToken = tokens.token(admin.toString(), List.of("ADMIN"), wishlist.email(admin));
    assertThat(get(adminToken).getStatus().value()).isEqualTo(403);
    assertThat(put("{\"enabled\":false}", adminToken).getStatus().value()).isEqualTo(403);
  }

  @Test
  @DisplayName("FR-019: enabled ausente o un campo extra → 400, sin cambios")
  void rejectsInvalidBodies() {
    String token = customerToken(ana);

    assertThat(put("{}", token).getStatus().value()).isEqualTo(400);
    assertThat(put("{\"enabled\":false,\"role\":\"ADMIN\"}", token).getStatus().value()).isEqualTo(400);
    assertThat(enabled(get(token))).isTrue();
  }

  private String customerToken(UUID customer) {
    return tokens.token(customer.toString(), List.of("CUSTOMER"), wishlist.email(customer));
  }

  private EntityExchangeResult<String> get(String token) {
    RestTestClient.RequestHeadersSpec<?> spec = client.get().uri(URI);
    if (token != null) {
      spec = spec.header("Authorization", "Bearer " + token);
    }
    return spec.exchange().returnResult(String.class);
  }

  private EntityExchangeResult<String> put(String body, String token) {
    RestTestClient.RequestBodySpec spec = client.put().uri(URI).contentType(MediaType.APPLICATION_JSON);
    if (token != null) {
      spec = spec.header("Authorization", "Bearer " + token);
    }
    return spec.body(body).exchange().returnResult(String.class);
  }

  private static boolean enabled(EntityExchangeResult<String> result) {
    return MAPPER.readTree(result.getResponseBody()).path("enabled").asBoolean();
  }

  private Instant updatedAt(UUID customer) {
    return jdbc.sql("SELECT updated_at FROM restock_email_preferences WHERE customer_id = :c")
        .param("c", customer)
        .query(Timestamp.class)
        .single()
        .toInstant();
  }
}

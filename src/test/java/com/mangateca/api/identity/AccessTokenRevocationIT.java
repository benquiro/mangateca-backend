package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})
class AccessTokenRevocationIT {

  private static final String ME = "/api/v1/users/me";

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TestTokens testTokens;

  private IdentityTestClient identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityTestClient(client, userRepository, transactionTemplate);
  }

  @Test
  @DisplayName("FR-016: el token de una cuenta sin cambios sigue siendo valido")
  void shouldAcceptTokenOfUntouchedAccount() {
    Session session = identity.registerAndLogin();

    assertThat(me(session.accessToken()).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("FR-016 / SC-002: tras bloquear la cuenta su token previo se rechaza con 401")
  void shouldRejectTokenAfterBlock() {
    Session session = identity.registerAndLogin();

    identity.block(session.userId());

    EntityExchangeResult<String> result = me(session.accessToken());
    assertThat(result.getStatus().value()).isEqualTo(401);
    assertThat(result.getResponseHeaders().getFirst("WWW-Authenticate")).startsWith("Bearer");
    assertThat(result.getResponseHeaders().getContentType().toString()).contains("problem+json");
  }

  @Test
  @DisplayName("FR-016 / SC-003: tras un cambio de rol el token previo se rechaza y un login nuevo sirve")
  void shouldRejectTokenAfterRoleChangeButAcceptNewLogin() {
    Session session = identity.registerAndLogin();

    transactionTemplate.executeWithoutResult(
        status ->
            userRepository
                .findById(session.userId())
                .orElseThrow()
                .changeRole(Role.ADMIN, Instant.now()));

    assertThat(me(session.accessToken()).getStatus().value()).isEqualTo(401);
    Session fresh = identity.session(session.userId(), session.email(), session.password());
    assertThat(me(fresh.accessToken()).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("FR-016: un token sin el claim token_version vale 0 para una cuenta con version 0")
  void shouldAcceptTokenWithoutClaimWhileVersionIsZero() {
    Session session = identity.registerAndLogin();
    String legacy = testTokens.token(session.userId().toString(), List.of("CUSTOMER"));

    assertThat(me(legacy).getStatus().value()).isEqualTo(200);
  }

  @Test
  @DisplayName("FR-016: un sujeto UUID inexistente conserva el comportamiento previo (401 en /users/me)")
  void shouldKeepPreviousBehaviourForUnknownSubject() {
    String token = testTokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));

    assertThat(me(token).getStatus().value()).isEqualTo(401);
  }

  @Test
  @DisplayName("H12: cambiar contrasena rechaza tokens previos inmediatamente y devuelve TokenResponse vigente")
  void shouldRejectOldTokenAfterPasswordChangeAndReturnFreshToken() throws Exception {
    Session first = identity.registerAndLogin();
    Session secondTab = identity.session(first.userId(), first.email(), first.password());
    assertThat(SignedJWT.parse(first.accessToken()).getHeader().getKeyID()).isNotBlank();

    EntityExchangeResult<String> changed =
        client
            .put()
            .uri("/api/v1/users/me/password")
            .header("Authorization", "Bearer " + first.accessToken())
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                "{\"currentPassword\":\""
                    + first.password()
                    + "\",\"newPassword\":\"Nueva-secreta-22\"}")
            .exchange()
            .returnResult(String.class);

    assertThat(changed.getStatus().value()).isEqualTo(200);
    JsonNode tokenBody = JsonMapper.builder().build().readTree(changed.getResponseBody());
    String freshToken = tokenBody.path("access_token").asString();
    assertThat(freshToken).isNotBlank().isNotEqualTo(first.accessToken());
    assertThat(tokenBody.path("token_type").asString()).isEqualTo("Bearer");
    assertThat(tokenBody.path("expires_in").asLong()).isPositive();

    assertThat(me(first.accessToken()).getStatus().value()).isEqualTo(401);
    assertThat(me(secondTab.accessToken()).getStatus().value()).isEqualTo(401);
    assertThat(me(freshToken).getStatus().value()).isEqualTo(200);
    assertThat(identity.refresh(first.refreshCookie()).getStatus().value()).isEqualTo(401);
    assertThat(identity.refresh(secondTab.refreshCookie()).getStatus().value()).isEqualTo(401);
  }

  private EntityExchangeResult<String> me(String accessToken) {
    return client
        .get()
        .uri(ME)
        .header("Authorization", "Bearer " + accessToken)
        .exchange()
        .returnResult(String.class);
  }
}

package com.mangateca.api.identity.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registro, inicio de sesion y renovacion por HTTP real para los IT del perfil. Cada sesion usa un
 * correo unico, asi que no hace falta limpiar tablas entre tests.
 */
public final class IdentityTestClient {

  public static final String PASSWORD = "S3cret-pass-123";

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final RestTestClient client;
  private final UserRepository userRepository;
  private final TransactionTemplate transactionTemplate;

  public IdentityTestClient(
      RestTestClient client,
      UserRepository userRepository,
      TransactionTemplate transactionTemplate) {
    this.client = client;
    this.userRepository = userRepository;
    this.transactionTemplate = transactionTemplate;
  }

  /** Sesion iniciada: el token de acceso y el valor de la cookie {@code refresh_token}. */
  public record Session(
      UUID userId, String email, String password, String accessToken, String refreshCookie) {}

  /** Registra un usuario con correo unico e inicia sesion. */
  public Session registerAndLogin() {
    String email = "u" + UUID.randomUUID() + "@example.com";
    UUID userId = register(email, "Flow");
    return session(userId, email, PASSWORD);
  }

  /** Registra un usuario con el correo y el nombre dados (sin iniciar sesion) y devuelve su id. */
  public UUID register(String email, String displayName) {
    EntityExchangeResult<String> registered =
        client
            .post()
            .uri("/api/v1/auth/register")
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                "{\"email\":\"" + email + "\",\"displayName\":\"" + displayName
                    + "\",\"password\":\"" + PASSWORD + "\"}")
            .exchange()
            .returnResult(String.class);
    assertThat(registered.getStatus().value()).isEqualTo(201);
    return UUID.fromString(MAPPER.readTree(registered.getResponseBody()).path("id").asString());
  }

  /** Inicia sesion con un usuario existente y exige 200. */
  public Session session(UUID userId, String email, String password) {
    EntityExchangeResult<String> result = login(email, password);
    assertThat(result.getStatus().value()).isEqualTo(200);
    return new Session(userId, email, password, accessToken(result), refreshCookieValue(result));
  }

  public EntityExchangeResult<String> login(String email, String password) {
    return client
        .post()
        .uri("/api/v1/auth/login")
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
        .exchange()
        .returnResult(String.class);
  }

  public EntityExchangeResult<String> refresh(String cookieValue) {
    return client
        .post()
        .uri("/api/v1/auth/refresh")
        .header("Cookie", "refresh_token=" + cookieValue)
        .exchange()
        .returnResult(String.class);
  }

  /** Deshabilita la cuenta mediante el dominio ({@code User.disable}). */
  public void disable(UUID userId) {
    transactionTemplate.executeWithoutResult(
        status -> userRepository.findById(userId).orElseThrow().disable(Instant.now()));
  }

  /**
   * Registra un usuario, lo promueve a ADMIN por dominio y despues inicia sesion, de modo que el
   * token ya trae el rol y la version vigentes.
   */
  public Session registerAdminAndLogin() {
    Session registered = registerAndLogin();
    transactionTemplate.executeWithoutResult(
        status ->
            userRepository
                .findById(registered.userId())
                .orElseThrow()
                .changeRole(Role.ADMIN, Instant.now()));
    return session(registered.userId(), registered.email(), registered.password());
  }

  /** Bloquea la cuenta mediante el dominio ({@code User.block}). */
  public void block(UUID userId) {
    transactionTemplate.executeWithoutResult(
        status -> userRepository.findById(userId).orElseThrow().block(Instant.now()));
  }

  /** Desbloquea la cuenta mediante el dominio ({@code User.unblock}). */
  public void unblock(UUID userId) {
    transactionTemplate.executeWithoutResult(
        status -> userRepository.findById(userId).orElseThrow().unblock(Instant.now()));
  }

  /** Bloquea por dominio a todo administrador habilitado cuyo id no este en {@code keep}. */
  public void blockOtherEnabledAdmins(UUID... keep) {
    Set<UUID> kept = Set.of(keep);
    transactionTemplate.executeWithoutResult(
        status ->
            userRepository.findAll().stream()
                .filter(User::isEnabledAdmin)
                .filter(user -> !kept.contains(user.getId()))
                .forEach(user -> user.block(Instant.now())));
  }

  public int tokenVersion(UUID userId) {
    return userRepository.findById(userId).orElseThrow().getTokenVersion();
  }

  /** Temporarily locks an account via domain logic reaching global login limit (H11 setup). */
  public void lockTemporarily(UUID userId) {
    Instant now = Instant.now();
    transactionTemplate.executeWithoutResult(
        status -> {
          User user = userRepository.findById(userId).orElseThrow();
          for (int i = 0; i < User.GLOBAL_LOGIN_MAX_FAILED_ATTEMPTS; i++) {
            user.registerFailedLogin(now, User.GLOBAL_LOGIN_MAX_FAILED_ATTEMPTS);
          }
        });
  }

  /** Provoca {@code times} logins fallidos (contrasena incorrecta) para el correo dado. */
  public void failLogins(String email, int times) {
    for (int i = 0; i < times; i++) {
      assertThat(login(email, "wrong-" + PASSWORD).getStatus().value()).isEqualTo(401);
    }
  }

  public static String accessToken(EntityExchangeResult<String> loginResult) {
    return MAPPER.readTree(loginResult.getResponseBody()).path("access_token").asString();
  }

  public static String refreshCookieValue(EntityExchangeResult<String> result) {
    String header = result.getResponseHeaders().getFirst("Set-Cookie");
    assertThat(header).isNotNull().startsWith("refresh_token=");
    return header.substring("refresh_token=".length(), header.indexOf(';'));
  }
}

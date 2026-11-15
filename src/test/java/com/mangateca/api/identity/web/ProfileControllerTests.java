package com.mangateca.api.identity.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import com.mangateca.api.identity.application.auth.AccountLockedException;
import com.mangateca.api.identity.application.password.InvalidCurrentPasswordException;
import com.mangateca.api.identity.application.password.PasswordChangeService;
import com.mangateca.api.identity.application.password.SamePasswordException;
import com.mangateca.api.identity.application.profile.ProfileService;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.identity.domain.Email;
import com.mangateca.api.identity.domain.PhoneChange;
import com.mangateca.api.identity.domain.PhoneNumber;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(ProfileController.class)
@ActiveProfiles("test")
@Import({
  IdentitySecurityConfiguration.class,
  JwtKeyConfiguration.class,
  ProfileMapperImpl.class,
  SecurityConfiguration.class,
  ProblemDetailsResponseWriter.class,
  ProblemDetailsAuthenticationEntryPoint.class,
  ProblemDetailsAccessDeniedHandler.class
})
class ProfileControllerTests {

  private static final String ME = "/api/v1/users/me";
  private static final String PASSWORD = ME + "/password";
  private static final String CURRENT = "Actual-secreta-1";
  private static final String NEW = "Nueva-secreta-22";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private MockMvcTester mvc;

  @MockitoBean private ProfileService profileService;

  @MockitoBean private PasswordChangeService passwordChangeService;

  private User user;

  @BeforeEach
  void setUp() {
    user =
        User.register(
            new Email("ana@example.com"),
            "Ana",
            "{bcrypt}hash-secreto",
            Role.CUSTOMER,
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    when(profileService.get(user.getId())).thenReturn(user);
    when(profileService.update(eq(user.getId()), any(), any())).thenReturn(user);
  }

  @Test
  @DisplayName("FR-001 / FR-021: GET devuelve el perfil con phone null presente y sin datos sensibles")
  void shouldReturnProfileWithoutSensitiveData() {
    MvcTestResult result = mvc.get().uri(ME).with(customer()).exchange();

    assertThat(result).hasStatus(200);
    JsonNode node = MAPPER.readTree(content(result));
    assertThat(node.path("id").asString()).isEqualTo(user.getId().toString());
    assertThat(node.path("email").asString()).isEqualTo("ana@example.com");
    assertThat(node.path("displayName").asString()).isEqualTo("Ana");
    assertThat(node.has("phone")).isTrue();
    assertThat(node.path("phone").isNull()).isTrue();
    assertThat(node.path("role").asString()).isEqualTo("CUSTOMER");
    for (String hidden : List.of("passwordHash", "failedLoginAttempts", "lockedUntil", "enabled")) {
      assertThat(node.has(hidden)).as(hidden).isFalse();
    }
    assertThat(content(result)).doesNotContain("hash-secreto");
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"\"", "\"   \""})
  @DisplayName("Escenario 3 / FR-002: displayName vacio o solo espacios responde 400 sin invocar el servicio")
  void shouldRejectBlankDisplayName(String value) {
    MvcTestResult result = patch("{\"displayName\":" + value + "}");

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("displayName");
    verify(profileService, never()).update(any(), any(), any());
  }

  @Test
  @DisplayName("Escenario 3 / FR-002: displayName de 101 caracteres responde 400")
  void shouldRejectTooLongDisplayName() {
    MvcTestResult result = patch("{\"displayName\":\"" + "a".repeat(101) + "\"}");

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("displayName");
    verify(profileService, never()).update(any(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"12345", "+56abc"})
  @DisplayName("Escenario 4 / FR-003: telefono invalido responde 400 con errors[].field = phone")
  void shouldRejectInvalidPhone(String phone) {
    MvcTestResult result = patch("{\"phone\":\"" + phone + "\"}");

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("phone");
    verify(profileService, never()).update(any(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"email\":\"otro@example.com\"}",
        "{\"role\":\"ADMIN\"}",
        "{\"enabled\":false}"
      })
  @DisplayName("Escenario 5 / FR-004: email, role o enabled no nulos responden 400 sin aplicar cambios")
  void shouldRejectProtectedField(String body) {
    MvcTestResult result = patch(body);

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).hasSize(1);
    verify(profileService, never()).update(any(), any(), any());
  }

  @Test
  @DisplayName("Escenario 5 / FR-004: los tres campos protegidos juntos producen un error por campo")
  void shouldReportEachProtectedField() {
    MvcTestResult result =
        patch("{\"email\":\"otro@example.com\",\"role\":\"ADMIN\",\"enabled\":true}");

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactlyInAnyOrder("email", "role", "enabled");
    verify(profileService, never()).update(any(), any(), any());
  }

  @Test
  @DisplayName("R3: PATCH {} conserva todo (displayName null y Keep)")
  void shouldKeepEverythingWhenBodyIsEmpty() {
    MvcTestResult result = patch("{}");

    assertThat(result).hasStatus(200);
    verify(profileService).update(eq(user.getId()), isNull(), eq(new PhoneChange.Keep()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"\"", "\"   \""})
  @DisplayName("Escenario 6 / R3: phone vacio o solo espacios elimina el telefono")
  void shouldRemovePhoneWhenBlank(String value) {
    MvcTestResult result = patch("{\"phone\":" + value + "}");

    assertThat(result).hasStatus(200);
    verify(profileService).update(eq(user.getId()), isNull(), eq(new PhoneChange.Remove()));
  }

  @Test
  @DisplayName("FR-003 / R4: el telefono se normaliza antes de llegar al servicio")
  void shouldNormalizePhone() {
    MvcTestResult result = patch("{\"phone\":\"+56 9 1234 5678\"}");

    assertThat(result).hasStatus(200);
    verify(profileService)
        .update(
            eq(user.getId()),
            isNull(),
            eq(new PhoneChange.Set(new PhoneNumber("+56912345678"))));
  }


  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"newPassword\":\"Nueva-secreta-22\"}|currentPassword",
        "{\"currentPassword\":\"Actual-secreta-1\"}|newPassword"
      })
  @DisplayName("US3 / FR-017: sin currentPassword o sin newPassword responde 400 por campo sin invocar el servicio")
  void shouldRejectMissingPasswordField(String input) {
    String[] parts = input.split("\\|");

    MvcTestResult result = putPassword(parts[0]);

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).isNotEmpty().containsOnly(parts[1]);
    verify(passwordChangeService, never()).change(any(), anyString(), anyString());
  }

  @ParameterizedTest
  @ValueSource(ints = {7, 65})
  @DisplayName("US3 Escenario 3 / FR-017: newPassword fuera de 8-64 caracteres responde 400 en newPassword")
  void shouldRejectNewPasswordOutsidePolicy(int length) {
    String tooShortOrLong = "a".repeat(length);

    MvcTestResult result = putPassword(body(CURRENT, tooShortOrLong));

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsOnly("newPassword");
    assertThat(content(result)).doesNotContain(CURRENT).doesNotContain(tooShortOrLong);
    verify(passwordChangeService, never()).change(any(), anyString(), anyString());
  }

  @Test
  @DisplayName("US3 Escenario 1 / H12: cambio valido responde 200 con TokenResponse")
  void shouldChangePassword() {
    when(passwordChangeService.change(user.getId(), CURRENT, NEW))
        .thenReturn(new AccessTokenIssuer.IssuedAccessToken("fresh-jwt-token", 900));

    MvcTestResult result = putPassword(body(CURRENT, NEW));

    assertThat(result).hasStatus(200);
    JsonNode body = MAPPER.readTree(content(result));
    assertThat(body.path("access_token").asString()).isEqualTo("fresh-jwt-token");
    assertThat(body.path("token_type").asString()).isEqualTo("Bearer");
    assertThat(body.path("expires_in").asLong()).isEqualTo(900);
    verify(passwordChangeService).change(user.getId(), CURRENT, NEW);
  }

  @Test
  @DisplayName("US3 Escenario 2 / R11: contrasena actual incorrecta responde 400 invalid-current-password")
  void shouldReportInvalidCurrentPassword() {
    doThrow(new InvalidCurrentPasswordException())
        .when(passwordChangeService)
        .change(user.getId(), CURRENT, NEW);

    MvcTestResult result = putPassword(body(CURRENT, NEW));

    assertThat(result).hasStatus(400);
    JsonNode node = MAPPER.readTree(content(result));
    assertThat(node.path("type").asString())
        .isEqualTo("urn:mangateca:problem:invalid-current-password");
    assertThat(node.path("detail").asString()).isEqualTo("La contraseña actual es incorrecta.");
    assertNoPasswords(result);
  }

  @Test
  @DisplayName("US3 Escenario 4 / FR-017: nueva igual a la actual responde 400 same-password en newPassword")
  void shouldReportSamePassword() {
    doThrow(new SamePasswordException())
        .when(passwordChangeService)
        .change(user.getId(), CURRENT, CURRENT);

    MvcTestResult result = putPassword(body(CURRENT, CURRENT));

    assertThat(result).hasStatus(400);
    JsonNode node = MAPPER.readTree(content(result));
    assertThat(node.path("type").asString()).isEqualTo("urn:mangateca:problem:same-password");
    assertThat(errorFields(result)).containsExactly("newPassword");
    assertThat(node.path("errors").get(0).path("message").asString()).isNotBlank();
    assertNoPasswords(result);
  }

  @Test
  @DisplayName("US3 Escenario 6 / R8: cuenta bloqueada responde 429 account-locked con Retry-After")
  void shouldReportAccountLocked() {
    doThrow(new AccountLockedException(Duration.ofMillis(90_500)))
        .when(passwordChangeService)
        .change(user.getId(), CURRENT, NEW);

    MvcTestResult result = putPassword(body(CURRENT, NEW));

    assertThat(result).hasStatus(429);
    assertThat(result.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("91");
    JsonNode node = MAPPER.readTree(content(result));
    assertThat(node.path("type").asString()).isEqualTo("urn:mangateca:problem:account-locked");
    assertThat(node.path("detail").asString()).isEqualTo("La cuenta está bloqueada temporalmente.");
    assertNoPasswords(result);
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 1, 1000})
  @DisplayName("R8: Retry-After es como minimo 1 segundo")
  void shouldUseAtLeastOneSecondInRetryAfter(long millis) {
    doThrow(new AccountLockedException(Duration.ofMillis(millis)))
        .when(passwordChangeService)
        .change(user.getId(), CURRENT, NEW);

    MvcTestResult result = putPassword(body(CURRENT, NEW));

    assertThat(result).hasStatus(429);
    assertThat(result.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  private RequestPostProcessor customer() {
    return jwt()
        .jwt(j -> j.subject(user.getId().toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
  }

  private MvcTestResult patch(String json) {
    return mvc.patch()
        .uri(ME)
        .with(customer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(json)
        .exchange();
  }

  private MvcTestResult putPassword(String json) {
    return mvc.put()
        .uri(PASSWORD)
        .with(customer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(json)
        .exchange();
  }

  private static String body(String current, String next) {
    return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
  }

  private static void assertNoPasswords(MvcTestResult result) {
    assertThat(content(result)).doesNotContain(CURRENT).doesNotContain(NEW);
  }

  private static String content(MvcTestResult result) {
    return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
  }

  private static List<String> errorFields(MvcTestResult result) {
    List<String> fields = new ArrayList<>();
    MAPPER.readTree(content(result)).path("errors").forEach(e -> fields.add(e.path("field").asString()));
    return fields;
  }
}

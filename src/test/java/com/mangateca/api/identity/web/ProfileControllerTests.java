package com.mangateca.api.identity.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.application.ProfileService;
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
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private MockMvcTester mvc;

  @MockitoBean private ProfileService profileService;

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

  private static String content(MvcTestResult result) {
    return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
  }

  private static List<String> errorFields(MvcTestResult result) {
    List<String> fields = new ArrayList<>();
    MAPPER.readTree(content(result)).path("errors").forEach(e -> fields.add(e.path("field").asString()));
    return fields;
  }
}

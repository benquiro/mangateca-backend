package com.mangateca.api.identity.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.mangateca.api.identity.application.profile.AddressService;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.identity.domain.AddressDetails;
import com.mangateca.api.identity.domain.ChileanRegion;
import com.mangateca.api.identity.domain.PhoneNumber;
import com.mangateca.api.identity.domain.ShippingAddress;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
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
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(AddressController.class)
@ActiveProfiles("test")
@Import({
  IdentitySecurityConfiguration.class,
  JwtKeyConfiguration.class,
  AddressMapperImpl.class,
  SecurityConfiguration.class,
  ProblemDetailsResponseWriter.class,
  ProblemDetailsAuthenticationEntryPoint.class,
  ProblemDetailsAccessDeniedHandler.class
})
class AddressControllerTests {

  private static final String ADDRESSES = "/api/v1/users/me/addresses";
  private static final String DEFAULT_ADDRESS = "/api/v1/users/me/default-address";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Autowired private MockMvcTester mvc;

  @MockitoBean private AddressService addressService;

  private final UUID userId = UUID.randomUUID();
  private ShippingAddress address;

  @BeforeEach
  void setUp() {
    address =
        ShippingAddress.create(
            userId,
            new AddressDetails(
                "Ana",
                new PhoneNumber("+56912345678"),
                "Calle 1",
                null,
                "Providencia",
                ChileanRegion.RM,
                null),
            Instant.parse("2026-01-01T00:00:00Z"));
    when(addressService.create(eq(userId), any(), anyBoolean())).thenReturn(address);
  }

  @Test
  @DisplayName("FR-007 / FR-021: POST sin recipient, street, commune, phone ni region produce un error por campo")
  void shouldReportEachMissingField() {
    MvcTestResult result = post("{}");

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result))
        .containsExactlyInAnyOrder("recipient", "street", "commune", "phone", "region");
    verifyNoInteractions(addressService);
  }

  @Test
  @DisplayName("FR-007: recipient 101, street 151, complement 101 y commune 101 producen 400 por campo")
  void shouldReportEachTooLongField() {
    MvcTestResult result =
        post(
            body(
                "a".repeat(101),
                "+56912345678",
                "a".repeat(151),
                "\"" + "a".repeat(101) + "\"",
                "a".repeat(101),
                "RM",
                "null"));

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result))
        .containsExactlyInAnyOrder("recipient", "street", "complement", "commune");
    verifyNoInteractions(addressService);
  }

  @Test
  @DisplayName("R4 / FR-021: region XX produce 400 con errors[].field = region")
  void shouldRejectUnknownRegionAsFieldError() {
    MvcTestResult result =
        post(body("Ana", "+56912345678", "Calle 1", "null", "Providencia", "XX", "null"));

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("region");
    verifyNoInteractions(addressService);
  }

  @Test
  @DisplayName("FR-007: postalCode 123456 produce 400 en postalCode")
  void shouldRejectInvalidPostalCode() {
    MvcTestResult result =
        post(body("Ana", "+56912345678", "Calle 1", "null", "Providencia", "RM", "\"123456\""));

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("postalCode");
    verifyNoInteractions(addressService);
  }

  @Test
  @DisplayName("FR-003: phone 123 produce 400 en phone")
  void shouldRejectInvalidPhone() {
    MvcTestResult result =
        post(body("Ana", "123", "Calle 1", "null", "Providencia", "RM", "null"));

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("phone");
    verifyNoInteractions(addressService);
  }

  @Test
  @DisplayName("FR-006: POST valido responde 201 con Location de la direccion creada")
  void shouldCreateAddress() {
    MvcTestResult result =
        post(body("Ana", "+56912345678", "Calle 1", "null", "Providencia", "RM", "null"));

    assertThat(result).hasStatus(201);
    assertThat(result.getResponse().getHeader("Location"))
        .isEqualTo(ADDRESSES + "/" + address.getId());
    verify(addressService).create(eq(userId), any(), eq(false));
  }

  @ParameterizedTest
  @ValueSource(strings = {"101", "0"})
  @DisplayName("FR-012 / R12: GET con size fuera de 1..100 responde 400")
  void shouldRejectInvalidPageSize(String size) {
    MvcTestResult result = mvc.get().uri(ADDRESSES + "?size=" + size).with(customer()).exchange();

    assertThat(result).hasStatus(400);
    verify(addressService, never()).list(any(), any());
  }

  @Test
  @DisplayName("Edge Cases: un addressId mal formado responde 400 sin invocar el servicio")
  void shouldRejectMalformedAddressId() {
    MvcTestResult result = mvc.get().uri(ADDRESSES + "/no-es-uuid").with(customer()).exchange();

    assertThat(result).hasStatus(400);
    verifyNoInteractions(addressService);
  }

  @Test
  @DisplayName("FR-010: PUT /default-address sin addressId responde 400")
  void shouldRequireAddressIdForDefault() {
    MvcTestResult result =
        mvc.put()
            .uri(DEFAULT_ADDRESS)
            .with(customer())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}")
            .exchange();

    assertThat(result).hasStatus(400);
    assertThat(errorFields(result)).containsExactly("addressId");
    verifyNoInteractions(addressService);
  }

  private static String body(
      String recipient,
      String phone,
      String street,
      String complementJson,
      String commune,
      String region,
      String postalCodeJson) {
    return "{\"recipient\":\"" + recipient + "\",\"phone\":\"" + phone + "\",\"street\":\"" + street
        + "\",\"complement\":" + complementJson + ",\"commune\":\"" + commune + "\",\"region\":\""
        + region + "\",\"postalCode\":" + postalCodeJson + "}";
  }

  private RequestPostProcessor customer() {
    return jwt()
        .jwt(j -> j.subject(userId.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
  }

  private MvcTestResult post(String json) {
    return mvc.post()
        .uri(ADDRESSES)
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

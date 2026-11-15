package com.mangateca.api.inventory.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.inventory.application.StockAdjustmentResult;
import com.mangateca.api.inventory.application.StockAdjustmentService;
import com.mangateca.api.inventory.application.StockQueryService;
import com.mangateca.api.inventory.application.StockView;
import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.AdminRef;
import com.mangateca.api.inventory.domain.StockMovement;
import com.mangateca.api.inventory.domain.StockMovementFixtures;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(AdminStockController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, InventoryMapperImpl.class })
class AdminStockControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID PRODUCT_ID = UUID.randomUUID();

	private static final UUID ADMIN_ID = UUID.randomUUID();

	private static final String URI = "/api/v1/admin/products/" + PRODUCT_ID + "/stock-movements";

	private static final String NOTE_501 = "n".repeat(501);

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private StockQueryService queryService;

	@MockitoBean
	private StockAdjustmentService adjustmentService;

	@MockitoBean
	private AccountEmails accountEmails;

	@BeforeEach
	void setUpAdminEmail() {
		Mockito.lenient().when(this.accountEmails.findEnabledEmailById(ADMIN_ID))
			.thenReturn(Optional.of("admin@example.com"));
	}

	static Stream<Arguments> invalidBodies() {
		return Stream.of(
				Arguments.of("delta 100001", "delta", "100001",
						(Consumer<Map<String, Object>>) body -> body.put("delta", 100_001)),
				Arguments.of("delta -100001", "delta", "100001",
						(Consumer<Map<String, Object>>) body -> {
							body.put("delta", -100_001);
							body.put("reason", "LOSS");
						}),
				Arguments.of("delta ausente", "delta", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> body.remove("delta")),
				Arguments.of("reason desconocido", "reason", "FOO",
						(Consumer<Map<String, Object>>) body -> body.put("reason", "FOO")),
				Arguments.of("reason ausente", "reason", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> body.remove("reason")),
				Arguments.of("version ausente", "version", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> body.remove("version")),
				Arguments.of("version negativa", "version", "-1",
						(Consumer<Map<String, Object>>) body -> body.put("version", -1)),
				Arguments.of("nota de 501 caracteres", "note", NOTE_501,
						(Consumer<Map<String, Object>>) body -> body.put("note", "  " + NOTE_501 + "  ")));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidBodies")
	@DisplayName("FR-004 / FR-005 / FR-020: cuerpo inválido responde 400 problem+json con errors[field], sin eco y sin invocar el servicio")
	void shouldReturn400WithoutCallingServiceWhenBodyIsInvalid(String caseName, String field, String sentValue,
			Consumer<Map<String, Object>> mutation) {
		Map<String, Object> body = validBody();
		mutation.accept(body);

		MvcTestResult result = post(body, admin());

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		JsonNode json = json(result);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json.path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).as("errors[].field").contains(field);
		assertThat(json.path("detail").asString()).doesNotContain(sentValue);
		Mockito.verifyNoInteractions(this.adjustmentService);
	}

	@Test
	@DisplayName("Edge Cases: nota de 500 caracteres con espacios externos se acepta y llega recortada al servicio")
	void shouldAcceptNoteOf500AfterStrip() {
		String note = "n".repeat(500);
		StockAdjustmentResult adjusted = result();
		given(this.adjustmentService.adjust(any())).willReturn(adjusted);
		Map<String, Object> body = validBody();
		body.put("note", "   " + note + "   ");

		MvcTestResult result = post(body, admin());

		assertThat(result).hasStatus(201);
		Mockito.verify(this.adjustmentService).adjust(argThat(cmd -> note.equals(cmd.note())));
	}

	@Test
	@DisplayName("H29 / R10: un administrador inexistente o deshabilitado en AccountEmails responde 401 sin invocar el servicio")
	void shouldReturn401WhenEmailClaimIsMissing() {
		given(this.accountEmails.findEnabledEmailById(ADMIN_ID)).willReturn(Optional.empty());

		MvcTestResult result = post(validBody(), jwt().jwt(j -> j.subject(ADMIN_ID.toString()))
			.authorities(new SimpleGrantedAuthority("ROLE_ADMIN")));

		assertUnauthorized(result);
	}

	@Test
	@DisplayName("R10: un token de administrador con sub que no es UUID responde 401 sin invocar el servicio")
	void shouldReturn401WhenSubjectIsNotUuid() {
		MvcTestResult result = post(validBody(),
				jwt().jwt(j -> j.subject("not-a-uuid"))
					.authorities(new SimpleGrantedAuthority("ROLE_ADMIN")));

		assertUnauthorized(result);
	}

	@Test
	@DisplayName("FR-009: un ajuste válido responde 201 con el stock y el movimiento")
	void shouldReturn201WithStockAndMovement() {
		StockAdjustmentResult adjusted = result();
		given(this.adjustmentService.adjust(any())).willReturn(adjusted);

		MvcTestResult result = post(validBody(), admin());

		assertThat(result).hasStatus(201);
		assertThat(result.getResponse().getHeader("Location")).isNull();
		JsonNode json = json(result);
		assertThat(json.path("stock").path("productId").asString()).isEqualTo(PRODUCT_ID.toString());
		assertThat(json.path("stock").path("quantity").asInt()).isEqualTo(10);
		assertThat(json.path("stock").path("lowStock").asBoolean()).isFalse();
		assertThat(json.path("stock").path("version").asLong()).isEqualTo(1);
		StockMovement movement = adjusted.movement();
		assertThat(json.path("movement").path("id").asString()).isEqualTo(movement.getId().toString());
		assertThat(json.path("movement").path("delta").asInt()).isEqualTo(10);
		assertThat(json.path("movement").path("quantityAfter").asInt()).isEqualTo(10);
		assertThat(json.path("movement").path("reason").asString()).isEqualTo("RESTOCK");
		assertThat(json.path("movement").path("adminId").asString()).isEqualTo(ADMIN_ID.toString());
		assertThat(json.path("movement").path("adminEmail").asString()).isEqualTo("admin@example.com");
		assertThat(json.path("movement").has("stockVersion")).isFalse();
		Mockito.verify(this.adjustmentService)
			.adjust(argThat(cmd -> cmd.productId().equals(PRODUCT_ID) && cmd.delta() == 10
					&& cmd.reason() == AdjustmentReason.RESTOCK && cmd.version() == 0
					&& cmd.by().id().equals(ADMIN_ID) && cmd.by().email().equals("admin@example.com")));
	}

	private void assertUnauthorized(MvcTestResult result) {
		assertThat(result).hasStatus(401);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo("about:blank");
		Mockito.verifyNoInteractions(this.adjustmentService);
	}

	private MvcTestResult post(Map<String, Object> body, JwtRequestPostProcessor token) {
		return this.mvc.post()
			.uri(URI)
			.with(token)
			.contentType(MediaType.APPLICATION_JSON)
			.content(MAPPER.writeValueAsString(body))
			.exchange();
	}

	private static JwtRequestPostProcessor admin() {
		return jwt().jwt(j -> j.subject(ADMIN_ID.toString()))
			.authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

	private static Map<String, Object> validBody() {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("delta", 10);
		body.put("reason", "RESTOCK");
		body.put("note", "Llegada de proveedor");
		body.put("version", 0);
		return body;
	}

	/** Resultado del servicio simulado, con un movimiento real creado desde el dominio. */
	private static StockAdjustmentResult result() {
		Instant at = Instant.parse("2026-03-01T12:00:00Z");
		StockMovement movement = StockMovementFixtures.restock(PRODUCT_ID, 10, "Llegada de proveedor",
				new AdminRef(ADMIN_ID, "admin@example.com"), at);
		return new StockAdjustmentResult(new StockView(PRODUCT_ID, 10, false, 1, at), movement);
	}

	private static JsonNode json(MvcTestResult result) {
		return MAPPER.readTree(result.getResponse().getContentAsByteArray());
	}

}

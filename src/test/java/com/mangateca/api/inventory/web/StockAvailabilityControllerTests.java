package com.mangateca.api.inventory.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.inventory.application.StockAvailability;
import com.mangateca.api.inventory.application.StockAvailabilityService;
import com.mangateca.api.inventory.config.InventorySecurityConfiguration;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Enlace y validación de {@code GET /api/v1/stock-availabilities} (research R9), sin token. */
@WebMvcTest(StockAvailabilityController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, InventorySecurityConfiguration.class, InventoryMapperImpl.class })
class StockAvailabilityControllerTests {

	private static final String URI = "/api/v1/stock-availabilities";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID A = UUID.randomUUID();

	private static final UUID B = UUID.randomUUID();

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private StockAvailabilityService service;

	static Stream<Arguments> invalidQueries() {
		return Stream.of(
				Arguments.of("parámetro ausente", "", "productIds"),
				Arguments.of("productIds vacío", "?productIds=", "productIds"),
				Arguments.of("hueco a,,b", "?productIds=" + A + ",," + B, "productIds[1]"),
				Arguments.of("segundo parámetro vacío", "?productIds=" + A + "&productIds=", "productIds[1]"),
				Arguments.of("formato inválido", "?productIds=abc", "productIds"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidQueries")
	@DisplayName("R9: entradas inválidas responden 400 problem+json con errors[field] y sin invocar el servicio")
	void shouldReturn400WhenQueryIsInvalid(String caseName, String query, String field) {
		MvcTestResult result = this.mvc.get().uri(URI + query).exchange();

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(fields(result)).contains(field);
		Mockito.verifyNoInteractions(this.service);
	}

	@Test
	@DisplayName("R9: un identificador con formato inválido usa el mensaje fijo sin eco del valor")
	void shouldUseFixedMessageForMalformedId() {
		MvcTestResult result = this.mvc.get().uri(URI + "?productIds=abc").exchange();

		assertThat(result).hasStatus(400);
		JsonNode json = json(result);
		assertThat(json.toString()).contains("Formato de valor inválido.");
		assertThat(json.path("detail").asString()).doesNotContain("abc");
	}

	static Stream<Arguments> invalidScenario3() {
		return Stream.of(
				Arguments.of("101 identificadores", ids(101)),
				Arguments.of("un identificador con formato inválido", A + ",no-es-uuid"),
				Arguments.of("lista vacía", ""),
				Arguments.of("60 identificadores repetidos dos veces", repeat(60)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidScenario3")
	@DisplayName("US5 escenario 3 / Clarify 5: más de 100, formato inválido o vacío responde 400")
	void shouldReturn400ForScenario3(String caseName, String ids) {
		MvcTestResult result = this.mvc.get().uri(URI + "?productIds=" + ids).exchange();

		assertThat(result).hasStatus(400);
		Mockito.verifyNoInteractions(this.service);
	}

	@Test
	@DisplayName("Edge Cases: 100 identificadores distintos se aceptan")
	void shouldAcceptExactly100Ids() {
		given(this.service.find(any())).willReturn(List.of());

		MvcTestResult result = this.mvc.get().uri(URI + "?productIds=" + ids(100)).exchange();

		assertThat(result).hasStatus(200);
	}

	@Test
	@DisplayName("R9: los espacios tras la coma se recortan y el servicio recibe la lista en orden")
	void shouldTrimSpacesAndPassListInOrder() {
		given(this.service.find(eq(List.of(A, B)))).willReturn(List.of(new StockAvailability(A, true)));

		MvcTestResult result = this.mvc.get().uri(URI + "?productIds=" + A + ", " + B).exchange();

		assertThat(result).hasStatus(200);
		JsonNode json = json(result);
		assertThat(json.size()).isEqualTo(1);
		assertThat(json.path(0).path("productId").asString()).isEqualTo(A.toString());
		assertThat(json.path(0).path("available").asBoolean()).isTrue();
		Mockito.verify(this.service).find(List.of(A, B));
	}

	private static String ids(int count) {
		return IntStream.range(0, count).mapToObj(i -> UUID.randomUUID().toString()).collect(Collectors.joining(","));
	}

	/** 60 identificadores repetidos dos veces: 120 enviados, 60 distintos. */
	private static String repeat(int distinct) {
		List<String> once = IntStream.range(0, distinct).mapToObj(i -> UUID.randomUUID().toString()).toList();
		List<String> twice = new ArrayList<>(once);
		twice.addAll(once);
		return String.join(",", twice);
	}

	private static List<String> fields(MvcTestResult result) {
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		return fields;
	}

	private static JsonNode json(MvcTestResult result) {
		return MAPPER.readTree(result.getResponse().getContentAsByteArray());
	}

}

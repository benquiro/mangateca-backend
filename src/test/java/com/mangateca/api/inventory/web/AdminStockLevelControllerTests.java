package com.mangateca.api.inventory.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.inventory.application.StockQueryService;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(AdminStockLevelController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, InventoryMapperImpl.class })
class AdminStockLevelControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String URI = "/api/v1/admin/stock-levels";

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private StockQueryService queryService;

	static Stream<Arguments> invalidQueries() {
		return Stream.of(
				Arguments.of("status desconocido", "?status=FOO", "status", null),
				Arguments.of("lowStock no booleano", "?lowStock=abc", "lowStock", null),
				Arguments.of("size 0", "?size=0", "size", "size debe ser mayor o igual que 1"),
				Arguments.of("size 101", "?size=101", "size", "size debe ser menor o igual que 100"),
				Arguments.of("page -1", "?page=-1", "page", "page debe ser mayor o igual que 0"),
				Arguments.of("page 501", "?page=501", "page", "page debe ser menor o igual que 500"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidQueries")
	@DisplayName("FR-014 / FR-020 / R12: parámetros inválidos responden 400 problem+json con errors[field] y sin invocar el servicio")
	void shouldReturn400WhenQueryIsInvalid(String caseName, String query, String field, String message) {
		MvcTestResult result = this.mvc.get().uri(URI + query).with(admin()).exchange();

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		JsonNode errors = MAPPER.readTree(result.getResponse().getContentAsByteArray()).path("errors");
		List<String> fields = new ArrayList<>();
		for (JsonNode error : errors) {
			fields.add(error.path("field").asString());
			if (message != null && field.equals(error.path("field").asString())) {
				assertThat(error.path("message").asString()).isEqualTo(message);
			}
		}
		assertThat(fields).as("errors[].field").contains(field);
		Mockito.verifyNoInteractions(this.queryService);
	}

	@Test
	@DisplayName("FR-014: sin parámetros el servicio recibe lowStock=false, status=null y PageRequest.of(0, 20)")
	void shouldPassDefaultsToService() {
		given(this.queryService.list(eq(false), eq(null), any())).willReturn(new PageImpl<>(List.of(),
				PageRequest.of(0, 20), 0));

		MvcTestResult result = this.mvc.get().uri(URI).with(admin()).exchange();

		assertThat(result).hasStatus(200);
		Mockito.verify(this.queryService).list(false, null, PageRequest.of(0, 20));
		JsonNode json = MAPPER.readTree(result.getResponse().getContentAsByteArray());
		assertThat(json.path("content")).isEmpty();
		assertThat(json.path("page").path("size").asInt()).isEqualTo(20);
	}

	@Test
	@DisplayName("H26: page=500 se acepta y llega al servicio como PageRequest.of(500, 20)")
	void shouldAcceptMaxPage500() {
		given(this.queryService.list(eq(false), eq(null), any())).willReturn(new PageImpl<>(List.of(),
				PageRequest.of(500, 20), 0));

		MvcTestResult result = this.mvc.get().uri(URI + "?page=500").with(admin()).exchange();

		assertThat(result).hasStatus(200);
		Mockito.verify(this.queryService).list(false, null, PageRequest.of(500, 20));
	}

	private static JwtRequestPostProcessor admin() {
		return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "admin@example.com"))
			.authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

}

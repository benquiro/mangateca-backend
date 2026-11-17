package com.mangateca.api.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.application.admin.ProductImageAdminService;
import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(AdminProductController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, CatalogMapperImpl.class })
class AdminProductControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private ProductAdminService service;

	@MockitoBean
	private ProductImageAdminService imageService;

	@MockitoBean
	private AccountEmails accountEmails;

	static Stream<Arguments> invalidBodies() {
		return Stream.of(
				Arguments.of("authorIds vacio", "authorIds", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> body.put("authorIds", List.of())),
				Arguments.of("genreIds repetidos", "genreIds", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> {
							String genre = UUID.randomUUID().toString();
							body.put("genreIds", List.of(genre, genre));
						}),
				Arguments.of("authorIds repetidos", "authorIds", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> {
							String author = UUID.randomUUID().toString();
							body.put("authorIds", List.of(author, author));
						}),
				Arguments.of("price cero", "price", "no-value-to-echo",
						(Consumer<Map<String, Object>>) body -> body.put("price", 0)),
				Arguments.of("coverUrl http", "coverUrl", "http://evil.example/cover.png",
						(Consumer<Map<String, Object>>) body -> body.put("coverUrl",
								"http://evil.example/cover.png")),
				Arguments.of("isbn con digito verificador invalido", "isbn", "978-4-08-882011-9",
						(Consumer<Map<String, Object>>) body -> body.put("isbn", "978-4-08-882011-9")));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidBodies")
	@DisplayName("US2 Escenario 2 / FR-007 / FR-022: cuerpo invalido responde 400 problem+json con errors[field], sin eco del valor y sin invocar el servicio")
	void shouldReturn400WithoutCallingServiceWhenBodyIsInvalid(String caseName, String field, String sentValue,
			Consumer<Map<String, Object>> mutation) {
		Map<String, Object> body = validBody();
		mutation.accept(body);

		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/admin/products")
			.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
			.contentType(MediaType.APPLICATION_JSON)
			.content(MAPPER.writeValueAsString(body))
			.exchange();

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		JsonNode json = MAPPER.readTree(result.getResponse().getContentAsByteArray());
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json.path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).as("errors[].field").contains(field);
		assertThat(json.path("detail").asString()).doesNotContain(sentValue);
		Mockito.verifyNoInteractions(this.service);
	}

	@org.junit.jupiter.api.Test
	@DisplayName("Un entero con decimales (pageCount 192.5) responde 400 en vez de truncarse, sin invocar el servicio")
	void shouldReturn400WhenIntegerFieldHasDecimals() {
		Map<String, Object> body = validBody();
		body.put("pageCount", 192.5);

		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/admin/products")
			.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
			.contentType(MediaType.APPLICATION_JSON)
			.content(MAPPER.writeValueAsString(body))
			.exchange();

		assertThat(result).hasStatus(400);
		Mockito.verifyNoInteractions(this.service);
	}

	private static Map<String, Object> validBody() {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("type", "MANGA");
		body.put("title", "Dragon Ball 1");
		body.put("synopsis", "Sinopsis de prueba");
		body.put("authorIds", List.of(UUID.randomUUID().toString()));
		body.put("publisherId", UUID.randomUUID().toString());
		body.put("genreIds", List.of(UUID.randomUUID().toString()));
		body.put("isbn", "978-4-08-882011-8");
		body.put("language", "es");
		body.put("pageCount", 192);
		body.put("publicationDate", "2024-01-15");
		body.put("price", 9990);
		body.put("coverUrl", "https://covers.example/cover.jpg");
		return body;
	}

}

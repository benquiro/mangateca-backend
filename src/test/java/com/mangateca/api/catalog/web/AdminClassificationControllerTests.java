package com.mangateca.api.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.catalog.application.admin.ClassificationAdminService;
import com.mangateca.api.catalog.application.admin.ClassificationProfileService;
import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest({ AdminClassificationController.class, AdminSeriesController.class })
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, CatalogMapperImpl.class })
class AdminClassificationControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private ClassificationAdminService service;

	@MockitoBean
	private ClassificationProfileService profiles;

	@Test
	@DisplayName("US1 Escenario 8 / FR-001 / FR-022: POST de serie sin descripción responde 400 problem+json con errors[field=description]")
	void shouldReturn400WhenSeriesDescriptionIsMissing() {
		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/admin/series")
			.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Dragon Ball\"}")
			.exchange();

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		boolean hasDescription = false;
		JsonNode body = MAPPER.readTree(result.getResponse().getContentAsByteArray());
		for (JsonNode error : body.path("errors")) {
			hasDescription |= "description".equals(error.path("field").asString());
		}
		assertThat(hasDescription).as("errors contiene field=description").isTrue();
		verifyNoInteractions(this.service);
	}

	@Test
	@DisplayName("FR-001: nombre de género de 100 caracteres con espacios alrededor se acepta (201) e invoca el servicio")
	void shouldAcceptGenreNameOfMaxLengthSurroundedBySpaces() {
		String name = "a".repeat(100);
		given(this.service.createGenre(any())).willReturn(Genre.create(name));

		MvcTestResult result = postGenre("  " + name + "  ");

		assertThat(result).hasStatus(201);
		verify(this.service).createGenre(any());
	}

	@Test
	@DisplayName("FR-001 / FR-022: nombre de género de 101 caracteres tras recortar responde 400 problem+json con errors[field=name]")
	void shouldReturn400WhenGenreNameExceedsMaxLengthAfterStripping() {
		MvcTestResult result = postGenre("  " + "a".repeat(101) + "  ");

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		boolean hasName = false;
		JsonNode body = MAPPER.readTree(result.getResponse().getContentAsByteArray());
		for (JsonNode error : body.path("errors")) {
			hasName |= "name".equals(error.path("field").asString());
		}
		assertThat(hasName).as("errors contiene field=name").isTrue();
		verifyNoInteractions(this.service);
	}

	private MvcTestResult postGenre(String name) {
		return this.mvc.post()
			.uri("/api/v1/admin/genres")
			.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"" + name + "\"}")
			.exchange();
	}

}

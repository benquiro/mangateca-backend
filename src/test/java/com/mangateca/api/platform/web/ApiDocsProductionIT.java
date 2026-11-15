package com.mangateca.api.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import com.mangateca.api.TestcontainersConfiguration;

/**
 * US3-4 / FR-011a / FR-012a (research R7): sin los perfiles dev y test la documentacion interactiva no se sirve.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = { "springdoc.api-docs.enabled=false", "springdoc.swagger-ui.enabled=false" })
@AutoConfigureMockMvc
class ApiDocsProductionIT {

	@Autowired
	private MockMvc mvc;

	@ParameterizedTest
	@ValueSource(strings = { "/v3/api-docs", "/v3/api-docs/swagger-config", "/swagger-ui.html",
			"/swagger-ui/index.html" })
	@DisplayName("US3-4 / FR-011a: con la documentación apagada, 404 Problem Details sin token (no 401)")
	void shouldAnswer404WhenDocsAreDisabled(String path) throws Exception {
		MockHttpServletResponse response = this.mvc.perform(get(path)).andReturn().getResponse();

		assertThat(response.getStatus()).as(path).isEqualTo(404);
		assertThat(response.getContentType()).startsWith("application/problem+json");
	}

	@Test
	@DisplayName("FR-012a: application.yaml apaga la documentación y fija forward-headers none; dev la enciende")
	void shouldDeclareProductionDefaultsInYaml() throws IOException {
		PropertySource<?> production = load("application.yaml");
		assertThat(production.getProperty("springdoc.api-docs.enabled")).isEqualTo(false);
		assertThat(production.getProperty("springdoc.swagger-ui.enabled")).isEqualTo(false);
		String rawForwardStrategy = String.valueOf(production.getProperty("server.forward-headers-strategy"));
		assertThat(new org.springframework.mock.env.MockEnvironment().resolvePlaceholders(rawForwardStrategy))
			.isEqualTo("none");

		PropertySource<?> dev = load("application-dev.yaml");
		assertThat(dev.getProperty("springdoc.api-docs.enabled")).isEqualTo(true);
		assertThat(dev.getProperty("springdoc.swagger-ui.enabled")).isEqualTo(true);
	}

	private static PropertySource<?> load(String resource) throws IOException {
		List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(resource, new ClassPathResource(resource));
		assertThat(sources).isNotEmpty();
		return sources.get(0);
	}

}

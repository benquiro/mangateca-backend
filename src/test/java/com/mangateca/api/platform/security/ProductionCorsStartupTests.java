package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.List;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * US4 / FR-012a, FR-013..FR-016: sin perfiles dev ni test el bean {@code corsFilter} falla al construirse, y una
 * excepcion de un metodo {@code @Bean} es la que impide arrancar la aplicacion. Sin contexto de Spring.
 */
class ProductionCorsStartupTests {

	private static final String EMPTY_MESSAGE = "La propiedad mangateca.cors.allowed-origins está vacía: producción "
			+ "exige al menos un origen https (MANGATECA_CORS_ALLOWED_ORIGINS).";

	private final ProblemDetailsResponseWriter writer = new ProblemDetailsResponseWriter(JsonMapper.builder().build());

	private CorsFilter filter(List<String> origins, String... profiles) {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles(profiles);
		return new SecurityConfiguration().corsFilter(new CorsProperties(origins), this.writer, environment);
	}

	@Test
	@DisplayName("US4-1 / US4-5: sin perfiles y sin orígenes no arranca")
	void shouldFailWithoutProfilesAndWithoutOrigins() {
		assertThatIllegalStateException().isThrownBy(() -> filter(List.of())).withMessage(EMPTY_MESSAGE);
	}

	@Test
	@DisplayName("US4-2: sin perfiles y con un origen http no arranca y nombra el origen")
	void shouldFailWithAnHttpOrigin() {
		assertThatIllegalStateException().isThrownBy(() -> filter(List.of("http://tienda.mangateca.com")))
			.withMessage("Origen no permitido en producción en mangateca.cors.allowed-origins: "
					+ "'http://tienda.mangateca.com'. Producción solo admite orígenes https.");
	}

	@Test
	@DisplayName("US4-3 / FR-016: con un origen https arranca; ese origen se acepta con credenciales y otro recibe 403")
	void shouldStartWithAnHttpsOrigin() throws ServletException, IOException {
		CorsFilter filter = filter(List.of("https://tienda.mangateca.com"));

		MockHttpServletResponse allowed = run(filter, "https://tienda.mangateca.com");
		assertThat(allowed.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo("https://tienda.mangateca.com");
		assertThat(allowed.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true");

		MockHttpServletResponse rejected = run(filter, "https://evil.example");
		assertThat(rejected.getStatus()).isEqualTo(403);
		assertThat(rejected.getContentType()).startsWith("application/problem+json");
	}

	@Test
	@DisplayName("US4-4 / FR-015: en dev y test no se exigen orígenes https ni lista no vacía")
	void shouldKeepRelaxedRulesInDevAndTest() {
		assertThat(filter(List.of("http://localhost:5173"), "dev")).isNotNull();
		assertThat(filter(List.of(), "test")).isNotNull();
	}

	@Test
	@DisplayName("FR-012a: un perfil que no es dev ni test (staging) aplica las reglas de producción")
	void shouldApplyProductionRulesToOtherProfiles() {
		assertThatIllegalStateException().isThrownBy(() -> filter(List.of(), "staging")).withMessage(EMPTY_MESSAGE);
	}

	@Test
	@DisplayName("US2-4 / FR-006: combinar dev con otro perfil (prod o staging) falla con IllegalStateException")
	void shouldFailWhenDevIsCombinedWithAnotherProfile() {
		assertThatIllegalStateException().isThrownBy(() -> filter(List.of("http://localhost:5173"), "dev", "prod"))
			.withMessageContaining("dev");
		assertThatIllegalStateException().isThrownBy(() -> filter(List.of("http://localhost:5173"), "dev", "staging"))
			.withMessageContaining("dev");
	}

	private static MockHttpServletResponse run(CorsFilter filter, String origin) throws ServletException, IOException {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products");
		request.setServletPath("/api/v1/products");
		request.addHeader(HttpHeaders.ORIGIN, origin);
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, new MockFilterChain());
		return response;
	}

}

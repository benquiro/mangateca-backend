package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;

/**
 * US3 / SC-003 / FR-009..FR-012 (contracts/http-hardening.md seccion 2): las cabeceras de seguridad llegan a las
 * seis cadenas y a toda clase de respuesta, incluidos los errores 401, 403, 404, 405 y 429.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "mangateca.rate-limit.general-requests-per-minute=2",
		"mangateca.cors.allowed-origins=http://localhost:5173" })
class SecurityHeadersIT {

	private static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";

	private static final String DOCS_CSP = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
			+ "img-src 'self' data:; connect-src 'self'; font-src 'self'; frame-ancestors 'none'; "
			+ "base-uri 'none'; form-action 'none'";

	private static final String HSTS = "max-age=31536000 ; includeSubDomains";

	private static final AtomicInteger ADDRESSES = new AtomicInteger(1);

	@Autowired
	private MockMvc mvc;

	@Autowired
	private TestTokens tokens;

	private static String newAddress() {
		int n = ADDRESSES.getAndIncrement();
		return "172.16." + ((n >> 8) & 0xFF) + "." + (n & 0xFF);
	}

	private MockHttpServletResponse send(MockHttpServletRequestBuilder builder) throws Exception {
		String address = newAddress();
		return this.mvc.perform(builder.with(request -> {
			request.setRemoteAddr(address);
			return request;
		})).andReturn().getResponse();
	}

	private String customerToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));
	}

	private static void assertHeaders(MockHttpServletResponse response, String expectedCsp) {
		assertCommonHeaders(response, expectedCsp);
		assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-cache, no-store, max-age=0, must-revalidate");
		assertThat(response.getHeader(HttpHeaders.PRAGMA)).isEqualTo("no-cache");
		assertThat(response.getHeader(HttpHeaders.EXPIRES)).isEqualTo("0");
	}

	private static void assertCommonHeaders(MockHttpServletResponse response, String expectedCsp) {
		assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
		assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
		assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
		assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(expectedCsp);
		assertThat(response.getHeader("Permissions-Policy")).isEqualTo("camera=(), microphone=(), geolocation=()");
		assertThat(response.getHeader("Strict-Transport-Security")).as("HSTS solo en peticiones seguras").isNull();
	}

	private void assertApi(MockHttpServletRequestBuilder builder, Integer expectedStatus) throws Exception {
		MockHttpServletResponse response = send(builder);
		if (expectedStatus != null) {
			assertThat(response.getStatus()).isEqualTo(expectedStatus);
		}
		assertHeaders(response, API_CSP);
	}

	@Test
	@DisplayName("US3-1 catálogo público (@Order 2): 200 y 429 llevan las cabeceras")
	void shouldHardenTheCatalogChain() throws Exception {
		assertApi(get("/api/v1/products"), 200);
		String address = newAddress();
		MockHttpServletResponse last = null;
		for (int i = 0; i < 3; i++) {
			last = this.mvc.perform(get("/api/v1/products").with(request -> {
				request.setRemoteAddr(address);
				return request;
			})).andReturn().getResponse();
			if (i < 2) {
				assertHeaders(last, API_CSP);
			}
		}
		assertThat(last.getStatus()).isEqualTo(429);
		assertHeaders(last, API_CSP);
	}

	@Test
	@DisplayName("US3-1 disponibilidad de stock (@Order 3): lleva las cabeceras")
	void shouldHardenTheStockChain() throws Exception {
		assertApi(get("/api/v1/stock-availabilities"), null);
	}

	@Test
	@DisplayName("US3-1 reseñas públicas (@Order 4): el 404 de un producto inexistente y el 429 llevan las cabeceras")
	void shouldHardenTheReviewChain() throws Exception {
		String path = "/api/v1/products/" + UUID.randomUUID() + "/reviews";
		String address = newAddress();
		MockHttpServletResponse last = null;
		for (int i = 0; i < 3; i++) {
			last = this.mvc.perform(get(path).with(request -> {
				request.setRemoteAddr(address);
				return request;
			})).andReturn().getResponse();
			if (i < 2) {
				assertThat(last.getStatus()).isEqualTo(404);
				assertHeaders(last, API_CSP);
			}
		}
		assertThat(last.getStatus()).isEqualTo(429);
		assertHeaders(last, API_CSP);
	}

	@Test
	@DisplayName("US3-1 autenticación (@Order 1): el 401 de un inicio de sesión fallido lleva las cabeceras")
	void shouldHardenTheAuthChain() throws Exception {
		assertApi(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"nadie-" + UUID.randomUUID() + "@example.com\",\"password\":\"Wrong-pass-999\"}"),
				401);
	}

	@Test
	@DisplayName("US3-1 cadena principal: 401, 403, 403 CORS, 404, 405 y 200 llevan las cabeceras")
	void shouldHardenTheMainChain() throws Exception {
		assertApi(get("/api/v1/users/me"), 401);
		assertApi(get("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken()), 403);
		assertApi(get("/actuator/health").header(HttpHeaders.ORIGIN, "https://evil.example"), 403);
		assertApi(get("/api/v1/no-existe").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken()), 404);
		assertApi(delete("/api/v1/auth/login").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken()), 405);
		assertApi(get("/actuator/health"), 200);
	}

	@Test
	@DisplayName("US3-1 métricas (@Order 0): el 401 sin credencial lleva las cabeceras")
	void shouldHardenTheMetricsChain() throws Exception {
		assertApi(get("/actuator/prometheus"), 401);
	}

	@Test
	@DisplayName("US3-2 / FR-012: HSTS solo en peticiones seguras")
	void shouldEmitHstsOnSecureRequests() throws Exception {
		MockHttpServletResponse response = send(get("/api/v1/products").secure(true));

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Strict-Transport-Security")).isEqualTo(HSTS);
	}

	@Test
	@DisplayName("US3-3 / FR-011: la documentación lleva su propia CSP y el resto de cabeceras iguales")
	void shouldServeDocsWithTheirOwnCsp() throws Exception {
		for (String path : List.of("/v3/api-docs", "/swagger-ui/index.html")) {
			MockHttpServletResponse response = send(get(path));

			assertThat(response.getStatus()).as(path).isEqualTo(200);
			// springdoc fija su propio Cache-Control ("no-store") y Spring Security no lo sobrescribe: es igual de
			// estricto, asi que para la documentacion solo se exige no-store (research R7).
			assertCommonHeaders(response, DOCS_CSP);
			assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
		}
	}

}

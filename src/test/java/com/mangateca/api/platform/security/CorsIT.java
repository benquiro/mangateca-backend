package com.mangateca.api.platform.security;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.json.JsonMapper;

/**
 * US3 / FR-020 / research R11: CORS con origen permitido y rechazo en Problem Details.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "mangateca.cors.allowed-origins=http://localhost:5173")
@AutoConfigureRestTestClient
class CorsIT {

	private static final String ALLOWED = "http://localhost:5173";

	private static final String EVIL = "https://evil.example";

	private static final String PASSWORD = "S3cret-pass-123";

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-022 / US3 CORS 1: origen permitido recibe cabeceras exactas, credenciales y Vary")
	void shouldAllowConfiguredOriginOnSimpleRequest() {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/actuator/health")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(200);
		HttpHeaders headers = result.getResponseHeaders();
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(ALLOWED);
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true");
		assertThat(String.join(",", headers.getOrEmpty(HttpHeaders.VARY))).contains("Origin");
	}

	@Test
	@DisplayName("FR-022 / US3 CORS 2: preflight permitido sin token anuncia métodos y cabeceras")
	void shouldAnswerPreflightWithoutToken() {
		EntityExchangeResult<String> result = preflight(ALLOWED);

		assertThat(result.getStatus().value()).isEqualTo(200);
		HttpHeaders headers = result.getResponseHeaders();
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(ALLOWED);
		assertThat(tokens(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS)))
			.contains("get", "post", "put", "patch", "delete");
		assertThat(tokens(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS)))
			.contains("authorization", "content-type");
	}

	@Test
	@DisplayName("FR-022 / US3 CORS 3: origen no permitido en petición simple recibe 403 Problem Details")
	void shouldRejectUnknownOriginOnSimpleRequest() {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/actuator/health")
			.header(HttpHeaders.ORIGIN, EVIL)
			.exchange()
			.returnResult(String.class);

		assertRejected(result, "/actuator/health");
	}

	@Test
	@DisplayName("FR-022 / US3 CORS 4: preflight de origen no permitido recibe 403 Problem Details")
	void shouldRejectUnknownOriginOnPreflight() {
		assertRejected(preflight(EVIL), "/api/v1/probes");
	}

	@Test
	@DisplayName("FR-026 / US4-3: el preflight permitido reutiliza su respuesta durante 1 hora (Max-Age 3600)")
	void shouldCachePreflightForOneHour() {
		EntityExchangeResult<String> result = preflight(ALLOWED);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(result.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_MAX_AGE)).isEqualTo("3600");
	}

	@Test
	@DisplayName("FR-025: una peticion real con origen permitido expone Location y Retry-After")
	void shouldExposeLocationAndRetryAfterOnSimpleRequests() {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/actuator/health")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.exchange()
			.returnResult(String.class);

		assertThat(exposedHeaders(result)).contains("location", "retry-after");
	}

	@Test
	@DisplayName("FR-010: una respuesta con origen permitido expone también X-Request-Id")
	void shouldExposeRequestIdHeader() {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/actuator/health")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.exchange()
			.returnResult(String.class);

		assertThat(exposedHeaders(result)).contains("location", "retry-after", "x-request-id");
	}

	@Test
	@DisplayName("FR-010: el preflight permite enviar X-Request-Id")
	void shouldAllowRequestIdHeaderOnPreflight() {
		EntityExchangeResult<String> result = this.client.options()
			.uri("/api/v1/probes")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "x-request-id")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(tokens(result.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS)))
			.contains("x-request-id");
	}

	@Test
	@DisplayName("034 US7 / FR-017: el preflight permite enviar Guest-Cart-Token (carrito de invitado desde el navegador)")
	void shouldAllowGuestCartTokenHeaderOnPreflight() {
		EntityExchangeResult<String> result = this.client.options()
			.uri("/api/v1/guest-carts/current")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "guest-cart-token")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(tokens(result.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS)))
			.contains("guest-cart-token");
	}

	@Test
	@DisplayName("US4-1 / FR-025: un POST que crea un recurso desde un origen permitido devuelve Location legible")
	void shouldExposeLocationOnCreatedResource() {
		String token = registerAndLogin().token();

		EntityExchangeResult<String> result = this.client.post()
			.uri("/api/v1/users/me/addresses")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"recipient\":\"Ana Pérez\",\"phone\":\"+56912345678\",\"street\":\"Av. Providencia 123\","
					+ "\"commune\":\"Providencia\",\"region\":\"RM\"}")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(201);
		assertThat(result.getResponseHeaders().getFirst(HttpHeaders.LOCATION)).isNotBlank();
		assertThat(exposedHeaders(result)).contains("location");
	}

	@Test
	@DisplayName("US4-2 / FR-025: la cuenta bloqueada responde 429 con Retry-After legible desde un origen permitido")
	void shouldExposeRetryAfterWhenTheAccountIsLocked() {
		Credentials credentials = registerAndLogin();
		for (int attempt = 0; attempt < 5; attempt++) {
			this.client.put()
				.uri("/api/v1/users/me/password")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + credentials.token())
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"currentPassword\":\"Wrong-pass-999\",\"newPassword\":\"Another-pass-456\"}")
				.exchange()
				.returnResult(String.class);
		}

		EntityExchangeResult<String> result = this.client.put()
			.uri("/api/v1/users/me/password")
			.header(HttpHeaders.ORIGIN, ALLOWED)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + credentials.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"Another-pass-456\"}")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(429);
		assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotBlank();
		assertThat(exposedHeaders(result)).contains("retry-after");
	}

	private record Credentials(String email, String token) {
	}

	private Credentials registerAndLogin() {
		String email = "cors-" + UUID.randomUUID() + "@example.com";
		this.client.post()
			.uri("/api/v1/auth/register")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + email + "\",\"displayName\":\"Cors\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.expectStatus()
			.isCreated();
		EntityExchangeResult<String> login = this.client.post()
			.uri("/api/v1/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);
		assertThat(login.getStatus().value()).isEqualTo(200);
		String token = JsonMapper.builder().build().readTree(login.getResponseBody()).get("access_token").asString();
		return new Credentials(email, token);
	}

	private static List<String> exposedHeaders(EntityExchangeResult<String> result) {
		String value = result.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS);
		assertThat(value).as("Access-Control-Expose-Headers").isNotNull();
		return tokens(value);
	}

	@Nested
	@TestPropertySource(properties = "mangateca.cors.allowed-origins=")
	@DisplayName("Sin orígenes configurados (falla cerrado)")
	class WithoutConfiguredOrigins {

		@Autowired
		private RestTestClient nestedClient;

		@Test
		@DisplayName("FR-022 / US3 CORS 5: cualquier Origin cruzado recibe 403 Problem Details")
		void shouldRejectAnyCrossOriginWhenNoOriginIsConfigured() {
			for (String origin : List.of(EVIL, ALLOWED)) {
				EntityExchangeResult<String> result = this.nestedClient.get()
					.uri("/actuator/health")
					.header(HttpHeaders.ORIGIN, origin)
					.exchange()
					.returnResult(String.class);

				assertRejected(result, "/actuator/health");
			}
		}

		@Test
		@DisplayName("FR-022 / US3 CORS 5: el preflight sin orígenes configurados recibe 403 Problem Details")
		void shouldRejectPreflightWhenNoOriginIsConfigured() {
			EntityExchangeResult<String> result = this.nestedClient.options()
				.uri("/api/v1/probes")
				.header(HttpHeaders.ORIGIN, ALLOWED)
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
				.exchange()
				.returnResult(String.class);

			assertRejected(result, "/api/v1/probes");
		}

	}

	private EntityExchangeResult<String> preflight(String origin) {
		return this.client.options()
			.uri("/api/v1/probes")
			.header(HttpHeaders.ORIGIN, origin)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type")
			.exchange()
			.returnResult(String.class);
	}

	private static List<String> tokens(String headerValue) {
		assertThat(headerValue).isNotNull();
		return Arrays.stream(headerValue.split(","))
			.map(value -> value.trim().toLowerCase(Locale.ROOT))
			.toList();
	}

	private static void assertRejected(EntityExchangeResult<String> result, String instance) {
		assertProblemDetails(result, 403, instance);
		assertThat(result.getResponseBody()).doesNotContain("Invalid CORS request");
		assertThat(result.getResponseHeaders().headerNames())
			.noneMatch(name -> name.toLowerCase(Locale.ROOT).startsWith("access-control-allow-"));
	}

}

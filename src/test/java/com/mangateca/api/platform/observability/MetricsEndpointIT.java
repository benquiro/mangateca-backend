package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.platform.security.MetricsCollectorProperties;

/** Feature 016 US3: /actuator/prometheus solo con la credencial del recolector. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
class MetricsEndpointIT {

	static final String SECRET = "test-collector-secret";

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-022: sin contraseña configurada el endpoint se niega a todos, incluso con una credencial")
	void shouldDenyEveryoneWhenNoPasswordIsConfigured() {
		for (String authorization : new String[] { null, basic("metrics", "x") }) {
			RestTestClient.RequestHeadersSpec<?> spec = this.client.get().uri("/actuator/prometheus");
			if (authorization != null) {
				spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
			}
			EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);

			assertThat(result.getStatus().value()).isIn(401, 403);
			assertThat(String.valueOf(result.getResponseBody())).doesNotContain("# HELP");
		}
	}

	private static String basic(String user, String password) {
		return "Basic " + java.util.Base64.getEncoder().encodeToString((user + ":" + password).getBytes());
	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = "mangateca.observability.metrics.password=" + SECRET)
	@AutoConfigureMetrics
	@AutoConfigureRestTestClient
	@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Con credencial del recolector")
	class WithCollectorCredential {

		@Autowired
		private RestTestClient nestedClient;

		@Autowired
		private TestTokens nestedTokens;

		@Autowired
		private MetricsCollectorProperties properties;

		private EntityExchangeResult<String> scrape(String authorization) {
			RestTestClient.RequestHeadersSpec<?> spec = this.nestedClient.get().uri("/actuator/prometheus");
			if (authorization != null) {
				spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
			}
			return spec.header("X-Request-Id", "scrape-1").exchange().returnResult(String.class);
		}

		@Test
		@DisplayName("FR-022: sin cabecera, con Basic incorrecto o con un Bearer de administrador -> 401 Problem Details")
		void shouldRejectOtherCredentials() {
			String adminJwt = this.nestedTokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
			for (String authorization : new String[] { null, basic("metrics", "wrong"), basic("other", SECRET),
					"Bearer " + adminJwt }) {
				EntityExchangeResult<String> result = scrape(authorization);

				assertThat(result.getStatus().value()).as(String.valueOf(authorization)).isEqualTo(401);
				assertThat(result.getResponseHeaders().getContentType().toString())
					.startsWith("application/problem+json");
				assertThat(ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody())
					.path("requestId")
					.asString()).isEqualTo("scrape-1");
			}
		}

		@Test
		@DisplayName("FR-019 / FR-021: la credencial correcta devuelve las series mínimas")
		void shouldExposeMinimumSeries() {
			this.nestedClient.get().uri("/api/v1/products").exchange().returnResult(String.class);

			EntityExchangeResult<String> result = scrape(basic("metrics", SECRET));

			assertThat(result.getStatus().value()).isEqualTo(200);
			assertThat(result.getResponseHeaders().getContentType().toString())
				.matches("(text/plain|application/openmetrics-text).*");
			String body = result.getResponseBody();
			assertThat(body).contains("http_server_requests_seconds_count", "jvm_memory_used_bytes",
					"jvm_threads_live_threads", "process_uptime_seconds", "hikaricp_connections_active",
					"mangateca_orders_placed_total", "mangateca_auth_login_failures_total",
					"mangateca_auth_lockouts_total");
			assertThat(hasSeries(body, "mangateca_payments_total", "outcome=\"approved\"")).isTrue();
			assertThat(hasSeries(body, "mangateca_payments_total", "outcome=\"declined\"")).isTrue();
			for (String reason : new String[] { "customer", "expired", "admin" }) {
				assertThat(hasSeries(body, "mangateca_orders_cancelled_total", "reason=\"" + reason + "\""))
					.as(reason)
					.isTrue();
			}
		}

		@Test
		@DisplayName("FR-024: las gauges de eventos pendientes y su antigüedad están en la exposición")
		void shouldExposeEventGauges() {
			String body = scrape(basic("metrics", SECRET)).getResponseBody();

			// Anclado a la linea: "mangateca_events_pending" es prefijo de la serie de antigüedad.
			for (String series : new String[] { "mangateca_events_pending",
					"mangateca_events_pending_oldest_age_seconds" }) {
				assertThat(body).as(series).containsPattern("(?m)^" + series + "(\\{[^}]*\\})? \\S+$");
			}
		}

		@Test
		@DisplayName("FR-022: la credencial del recolector no sirve en la API de negocio")
		void shouldNotAuthenticateBusinessApi() {
			EntityExchangeResult<String> result = this.nestedClient.get()
				.uri("/api/v1/orders")
				.header(HttpHeaders.AUTHORIZATION, basic("metrics", SECRET))
				.exchange()
				.returnResult(String.class);

			assertThat(result.getStatus().value()).isEqualTo(401);
		}

		@Test
		@DisplayName("FR-022: la contraseña no aparece en los logs ni en toString")
		void shouldNeverPrintThePassword(CapturedOutput output) {
			scrape(basic("metrics", SECRET));
			scrape(basic("metrics", "wrong"));

			assertThat(output.getAll()).doesNotContain(SECRET);
			assertThat(this.properties.toString()).doesNotContain(SECRET).contains("***");
		}

	}

	/** Existe alguna linea de la serie {@code name} con la etiqueta dada. */
	static boolean hasSeries(String body, String name, String label) {
		return body.lines()
			.anyMatch(line -> (line.startsWith(name + "{") || line.startsWith(name + " ")) && line.contains(label));
	}

}

package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import org.springframework.http.MediaType;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;

/** FR-008 / FR-009 / SC-006: ni los logs ni las metricas contienen datos personales. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityPrivacyIT {

	static final String EMAIL = "privacy-check@example.com";

	static final String COLLECTOR_SECRET = "privacy-collector-secret";

	static final String PASSWORD = "Pr1vacy-pass-123";

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-008 / FR-009: la salida no contiene correo, contraseña, tokens ni query string")
	void shouldNotLeakPersonalDataToLogs(CapturedOutput output) {
		String[] tokens = runPrivacyFlow(this.client);

		String all = output.getAll();
		assertThat(all).doesNotContain(EMAIL)
			.doesNotContain(PASSWORD)
			.doesNotContain(tokens[0])
			.doesNotContain(tokens[1])
			.doesNotContain("secret-q")
			.doesNotContain("email=");
	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = "mangateca.observability.metrics.password=" + COLLECTOR_SECRET)
	@AutoConfigureMetrics
	@AutoConfigureRestTestClient
	@Import(TestcontainersConfiguration.class)
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Metricas")
	class Metrics {

		@Autowired
		private RestTestClient nestedClient;

		@Test
		@DisplayName("FR-020 / SC-006: ningun valor de tag contiene @ ni un UUID, y no aparece el correo")
		void shouldNotLeakPersonalDataToMetricTags() {
			runPrivacyFlow(this.nestedClient);

			EntityExchangeResult<String> scrape = this.nestedClient.get()
				.uri("/actuator/prometheus")
				.headers(headers -> headers.setBasicAuth("metrics", COLLECTOR_SECRET))
				.exchange()
				.returnResult(String.class);

			assertThat(scrape.getStatus().value()).isEqualTo(200);
			String body = scrape.getResponseBody();
			assertThat(body).doesNotContain(EMAIL);
			Matcher tags = Pattern.compile("=\"([^\"]*)\"").matcher(body);
			while (tags.find()) {
				String value = tags.group(1);
				assertThat(value).doesNotContain("@").doesNotMatch(".*[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}.*");
			}
		}

	}

	/** Registro, login fallido y correcto, perfil y listado con query sensible. Devuelve {access, refresh}. */
	static String[] runPrivacyFlow(RestTestClient client) {
		client.post()
			.uri("/api/v1/auth/register")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + EMAIL + "\",\"displayName\":\"Privacy\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);
		client.post()
			.uri("/api/v1/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + EMAIL + "\",\"password\":\"Wrong-pass-999\"}")
			.exchange()
			.returnResult(String.class);
		EntityExchangeResult<String> login = client.post()
			.uri("/api/v1/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);
		JsonNode json = ObservabilityTestSupport.MAPPER.readTree(login.getResponseBody());
		String access = json.path("access_token").asString();
		String setCookie = String.join(";", login.getResponseHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
		String refresh = setCookie.replaceAll("(?s).*refresh_token=([^;]+).*", "$1");
		client.get()
			.uri("/api/v1/users/me")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
			.exchange()
			.returnResult(String.class);
		client.get()
			.uri("/api/v1/products?email=" + EMAIL + "&token=secret-q")
			.exchange()
			.returnResult(String.class);
		return new String[] { access, refresh };
	}

}

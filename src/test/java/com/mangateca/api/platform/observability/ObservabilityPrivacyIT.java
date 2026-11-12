package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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

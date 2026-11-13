package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;

/**
 * FR-004 / FR-012 (research R4): sin proxy de confianza ({@code forward-headers-strategy: none}) las cabeceras
 * {@code X-Forwarded-*} se ignoran. Tomcat real: solo su {@code RemoteIpValve} las aplicaria. Todas las
 * peticiones salen de la misma direccion, asi que un unico test comparte la cuota.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "mangateca.rate-limit.general-requests-per-minute=3" })
@AutoConfigureRestTestClient
class UntrustedForwardedHeadersIT {

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-004 / FR-012: X-Forwarded-For se ignora (la cuota sigue la dirección real) y X-Forwarded-Proto no activa HSTS")
	void shouldIgnoreForwardedHeadersWithoutATrustedProxy() {
		for (int i = 1; i <= 3; i++) {
			EntityExchangeResult<String> result = get("203.0.113." + i);
			assertThat(result.getStatus().value()).isEqualTo(200);
			assertThat(result.getResponseHeaders().getFirst("Strict-Transport-Security")).isNull();
		}

		assertThat(get("203.0.113.99").getStatus().value()).isEqualTo(429);
	}

	private EntityExchangeResult<String> get(String forwardedFor) {
		return this.client.get()
			.uri("/api/v1/products")
			.header("X-Forwarded-For", forwardedFor)
			.header("X-Forwarded-Proto", "https")
			.header(HttpHeaders.ACCEPT, "application/json")
			.exchange()
			.returnResult(String.class);
	}

}

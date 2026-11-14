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
 * FR-004 / FR-012 (research R4): detras de un proxy de confianza ({@code native} + {@code internal-proxies}) la
 * cuota sigue la direccion de {@code X-Forwarded-For} y {@code X-Forwarded-Proto: https} activa HSTS.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "mangateca.rate-limit.general-requests-per-minute=3", "server.forward-headers-strategy=native",
				"server.tomcat.remoteip.internal-proxies=127\\.0\\.0\\.1|::1|0:0:0:0:0:0:0:1" })
@AutoConfigureRestTestClient
class TrustedProxyIT {

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-004: la cuota se cuenta por la dirección de X-Forwarded-For de un proxy de confianza")
	void shouldCountByForwardedAddress() {
		for (int i = 0; i < 3; i++) {
			assertThat(get("203.0.113.1", null).getStatus().value()).isEqualTo(200);
		}

		assertThat(get("203.0.113.1", null).getStatus().value()).isEqualTo(429);
		assertThat(get("203.0.113.2", null).getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("FR-012: X-Forwarded-Proto: https de un proxy de confianza activa HSTS")
	void shouldEmitHstsBehindATrustedProxy() {
		EntityExchangeResult<String> result = get("203.0.113.3", "https");

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(result.getResponseHeaders().getFirst("Strict-Transport-Security"))
			.isEqualTo("max-age=31536000 ; includeSubDomains");
	}

	private EntityExchangeResult<String> get(String forwardedFor, String proto) {
		RestTestClient.RequestHeadersSpec<?> request = this.client.get()
			.uri("/api/v1/products")
			.header("X-Forwarded-For", forwardedFor)
			.header(HttpHeaders.ACCEPT, "application/json");
		if (proto != null) {
			request = request.header("X-Forwarded-Proto", proto);
		}
		return request.exchange().returnResult(String.class);
	}

}

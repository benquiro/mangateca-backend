package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.order.support.OrderClient;

/**
 * 021 FR-001 / SC-004: los cuatro informes del panel exigen rol ADMIN. Sin token o con token inválido → 401; con rol
 * CUSTOMER → 403; con rol ADMIN → 200 (Constitución V). Vive en {@code order} porque tres de las cuatro rutas son de
 * este módulo.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminReportSecurityIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	private OrderClient client;

	@BeforeEach
	void setUp() {
		this.client = new OrderClient(this.restClient);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "sales", "best-sellers", "pending-orders", "low-stock-products" })
	@DisplayName("Sin token → 401 ProblemDetail")
	void shouldRejectGuest(String report) {
		assertProblem(this.client.report(report, "", null), 401);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "sales", "best-sellers", "pending-orders", "low-stock-products" })
	@DisplayName("Token inválido → 401 ProblemDetail")
	void shouldRejectInvalidToken(String report) {
		assertProblem(this.client.report(report, "", "no-es-un-token"), 401);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "sales", "best-sellers", "pending-orders", "low-stock-products" })
	@DisplayName("Rol CUSTOMER → 403 ProblemDetail")
	void shouldRejectCustomer(String report) {
		String token = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), "ana@example.com");

		assertProblem(this.client.report(report, "", token), 403);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "sales", "best-sellers", "pending-orders", "low-stock-products" })
	@DisplayName("Rol ADMIN → 200")
	void shouldAllowAdmin(String report) {
		String token = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");

		EntityExchangeResult<String> result = this.client.report(report, "", token);

		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
	}

	private static void assertProblem(EntityExchangeResult<String> result, int status) {
		assertThat(result.getStatus().value()).isEqualTo(status);
		assertThat(result.getResponseHeaders().getContentType()).isNotNull()
			.satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
		assertThat(json(result).path("status").asInt()).isEqualTo(status);
	}

}

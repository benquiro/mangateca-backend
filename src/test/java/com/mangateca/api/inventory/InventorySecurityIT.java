package com.mangateca.api.inventory;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;

/**
 * US6 / FR-015 / FR-019 / SC-006: las cuatro operaciones administrativas exigen rol ADMIN (la
 * autorizacion se resuelve antes que la validacion del cuerpo) y la disponibilidad sigue siendo
 * publica.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class InventorySecurityIT {

	private static final String PRODUCT_ID = "00000000-0000-0000-0000-000000000001";

	private static final String VALID_BODY = "{\"delta\":1,\"reason\":\"RESTOCK\",\"version\":0}";

	private static final String INVALID_BODY = "{}";

	private static final String ADMIN_EMAIL = "admin@example.com";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@ParameterizedTest(name = "{0}")
	@MethodSource("adminOperations")
	@DisplayName("US6 escenario 1: sin token las 4 operaciones admin responden 401 Problem Details")
	void shouldReturn401ProblemDetailsWithoutToken(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.uri(), VALID_BODY, null);

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(401);
		assertProblemDetails(result, 401, op.path());
	}

	@Test
	@DisplayName("US6 escenario 1: el POST de un ajuste sin token responde 401 application/problem+json")
	void shouldReturn401ProblemJsonForAnonymousAdjustment() {
		EntityExchangeResult<String> result = exchange(HttpMethod.POST,
				"/api/v1/admin/products/" + PRODUCT_ID + "/stock-movements", VALID_BODY, null);

		assertThat(result.getStatus().value()).isEqualTo(401);
		assertThat(result.getResponseHeaders().getContentType()).isNotNull()
			.matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@ParameterizedTest(name = "cuerpo {0}")
	@MethodSource("customerBodies")
	@DisplayName("US6 escenario 2: CUSTOMER recibe 403 en el POST de ajuste, con cuerpo valido o invalido, nunca 400")
	void shouldReturn403ForCustomerAdjustmentWhateverTheBody(String label, String body) {
		String path = "/api/v1/admin/products/" + PRODUCT_ID + "/stock-movements";

		EntityExchangeResult<String> result = exchange(HttpMethod.POST, path, body, customerToken());

		assertThat(result.getStatus().value()).as(label).isEqualTo(403);
		assertProblemDetails(result, 403, path);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("readOperations")
	@DisplayName("US6 escenario 3: CUSTOMER recibe 403 Problem Details en las tres lecturas")
	void shouldReturn403ForCustomerOnReads(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.uri(), null, customerToken());

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(403);
		assertProblemDetails(result, 403, op.path());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("adminOperations")
	@DisplayName("US6 escenario 3: ADMIN con email no recibe 401 ni 403 en ninguna de las 4 operaciones")
	void shouldNotReturn401Or403ForAdmin(Operation op) {
		String body = op.method() == HttpMethod.POST ? VALID_BODY : null;

		EntityExchangeResult<String> result = exchange(op.method(), op.uri(), body, adminToken());

		assertThat(result.getStatus().value()).as(op.toString()).isNotIn(401, 403);
	}

	@Test
	@DisplayName("US6 / FR-015: la disponibilidad responde 200 sin token")
	void shouldAllowAvailabilityWithoutToken() {
		EntityExchangeResult<String> result = exchange(HttpMethod.GET, availabilityUri(), null, null);

		assertThat(result.getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("US6 / FR-015: la disponibilidad responde 200 con un token caducado")
	void shouldAllowAvailabilityWithExpiredToken() {
		Instant now = Instant.now();
		String expired = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), now.minusSeconds(7200),
				now.minusSeconds(3600));

		EntityExchangeResult<String> result = exchange(HttpMethod.GET, availabilityUri(), null, expired);

		assertThat(result.getStatus().value()).isEqualTo(200);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("writeMethods")
	@DisplayName("US6 / FR-019: las escrituras anonimas a la ruta de disponibilidad responden 401")
	void shouldReturn401ForAnonymousWritesToAvailability(HttpMethod method) {
		EntityExchangeResult<String> result = exchange(method, availabilityUri(), null, null);

		assertThat(result.getStatus().value()).as(method.name()).isEqualTo(401);
	}

	static Stream<Operation> readOperations() {
		return Stream.of(
				new Operation(HttpMethod.GET, "/api/v1/admin/products/" + PRODUCT_ID + "/stock"),
				new Operation(HttpMethod.GET, "/api/v1/admin/products/" + PRODUCT_ID + "/stock-movements"),
				new Operation(HttpMethod.GET, "/api/v1/admin/stock-levels"));
	}

	static Stream<Operation> adminOperations() {
		return Stream.concat(readOperations(),
				Stream.of(new Operation(HttpMethod.POST, "/api/v1/admin/products/" + PRODUCT_ID + "/stock-movements")));
	}

	static Stream<Arguments> customerBodies() {
		return Stream.of(Arguments.of("valido", VALID_BODY),
				Arguments.of("invalido", INVALID_BODY));
	}

	static Stream<HttpMethod> writeMethods() {
		return Stream.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE);
	}

	private static String availabilityUri() {
		return "/api/v1/stock-availabilities?productIds=" + PRODUCT_ID;
	}

	private String customerToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));
	}

	private String adminToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), ADMIN_EMAIL);
	}

	private EntityExchangeResult<String> exchange(HttpMethod method, String uri, String body, String bearer) {
		RestTestClient.RequestBodySpec request = this.client.method(method).uri(uri);
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	record Operation(HttpMethod method, String uri) {

		String path() {
			int query = this.uri.indexOf('?');
			return query < 0 ? this.uri : this.uri.substring(0, query);
		}

		@Override
		public String toString() {
			return this.method + " " + path();
		}

	}

}

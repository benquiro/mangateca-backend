package com.mangateca.api.catalog;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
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
 * FR-021 / SC-005 / US7 Escenarios 1 y 2: todo el espacio {@code /api/v1/admin/**} exige rol
 * ADMIN; la autorizacion se resuelve antes que la validacion del cuerpo.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminSecurityIT {

	private static final String ID = UUID.fromString("00000000-0000-0000-0000-000000000001").toString();

	private static final String PRODUCT_BODY = """
			{"title":"Dragon Ball 1","isbn":"9781569319208","price":9.99,"publisherId":"%s","version":0}
			""".formatted(ID);

	private static final String STATUS_BODY = "{\"status\":\"PUBLISHED\",\"version\":0}";

	private static final String NAMED_BODY = "{\"name\":\"Nombre\"}";

	private static final String SERIES_BODY = "{\"name\":\"Serie\",\"description\":\"Descripcion\"}";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / US7 escenario 1: sin token responde 401 Problem Details")
	void shouldReturn401ProblemDetailsWithoutToken(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.validUri(), op.validBody(), null);

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(401);
		assertProblemDetails(result, 401, op.validPath());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / SC-005 / US7 escenario 2: CUSTOMER con cuerpo valido responde 403 Problem Details")
	void shouldReturn403ProblemDetailsForCustomerWithValidBody(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.validUri(), op.validBody(), customerToken());

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(403);
		assertProblemDetails(result, 403, op.validPath());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / SC-005 / US7 escenario 2: CUSTOMER con cuerpo invalido responde 403, nunca 400")
	void shouldReturn403NeverBadRequestForCustomerWithInvalidBody(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.invalidUri(), op.invalidBody(),
				customerToken());

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(403);
		assertThat(result.getResponseHeaders().getContentType()).as(op.toString())
			.isNotNull()
			.matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / US7 escenario 1: ADMIN no recibe 401 ni 403")
	void shouldNotReturn401Or403ForAdmin(Operation op) {
		String admin = this.tokens.token("admin-1", List.of("ADMIN"));

		int valid = exchange(op.method(), op.validUri(), op.validBody(), admin).getStatus().value();
		int invalid = exchange(op.method(), op.invalidUri(), op.invalidBody(), admin).getStatus().value();

		assertThat(valid).as(op + " (cuerpo valido)").isNotIn(401, 403);
		assertThat(invalid).as(op + " (cuerpo invalido)").isNotIn(401, 403);
	}

	static Stream<Operation> operations() {
		List<Operation> ops = new ArrayList<>();
		String products = "/api/v1/admin/products";
		String product = products + "/" + ID;
		ops.add(new Operation(HttpMethod.GET, products, null, null));
		ops.add(new Operation(HttpMethod.POST, products, PRODUCT_BODY, "{}"));
		ops.add(new Operation(HttpMethod.GET, product, null, null));
		ops.add(new Operation(HttpMethod.PUT, product, PRODUCT_BODY, "{}"));
		ops.add(new Operation(HttpMethod.DELETE, product + "?version=0", null, product, null));
		ops.add(new Operation(HttpMethod.PUT, product + "/status", STATUS_BODY, "{}"));
		for (String type : List.of("authors", "publishers", "genres", "series")) {
			String body = "series".equals(type) ? SERIES_BODY : NAMED_BODY;
			String collection = "/api/v1/admin/" + type;
			String item = collection + "/" + ID;
			ops.add(new Operation(HttpMethod.GET, collection, null, null));
			ops.add(new Operation(HttpMethod.POST, collection, body, "{}"));
			ops.add(new Operation(HttpMethod.GET, item, null, null));
			ops.add(new Operation(HttpMethod.PUT, item, body, "{}"));
			ops.add(new Operation(HttpMethod.DELETE, item, null, null));
		}
		return ops.stream();
	}

	private String customerToken() {
		return this.tokens.token("customer-1", List.of("CUSTOMER"));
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

	record Operation(HttpMethod method, String validUri, String validBody, String invalidUri, String invalidBody) {

		Operation(HttpMethod method, String uri, String validBody, String invalidBody) {
			this(method, uri, validBody, uri, invalidBody);
		}

		String validPath() {
			int query = this.validUri.indexOf('?');
			return query < 0 ? this.validUri : this.validUri.substring(0, query);
		}

		@Override
		public String toString() {
			return this.method + " " + validPath();
		}

	}

}

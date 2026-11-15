package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.platform.observability.TracingTestSupport.SpanInspector;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/** FR-026 / SC-010: ninguna traza exporta PII, tokens, contraseñas, http.url, parámetros SQL ni argumentos Redis. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "management.tracing.sampling.probability=1.0",
				"mangateca.payments.simulator.auto-deliver=true",
				"mangateca.payments.simulator.delivery-delay=PT0.1S" })
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class })
class TraceDataHygieneIT {

	private static final String EMAIL = "trace-hygiene@example.com";

	private static final String PASSWORD = "Hyg1ene-Secret-Pass-987";

	private static final String PAYMENT_TOKEN = "tok_hygiene_secret_42";

	private static final String QUERY_CANARY = "canaryQuerySecret99";

	private static final String TOKEN_CANARY = "canaryTokenQuery88";

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private SpanInspector spans;

	@BeforeEach
	void resetState() {
		this.spans.reset();
	}

	@Test
	@DisplayName("FR-026 / SC-010: atributos y eventos de pasos sin PII, http.url, jdbc.params ni argumentos Redis")
	void shouldNotLeakSensitiveDataIntoAnySpan() {
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		OrderTestData orders = new OrderTestData(this.jdbc);
		orders.clear();
		carts.clear();
		catalog.clear();

		this.client.post()
			.uri("/api/v1/auth/register")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + EMAIL + "\",\"displayName\":\"Hygiene\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);

		EntityExchangeResult<String> login = this.client.post()
			.uri("/api/v1/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);
		assertThat(login.getStatus().value()).isEqualTo(200);
		JsonNode loginJson = ObservabilityTestSupport.MAPPER.readTree(login.getResponseBody());
		String accessToken = loginJson.path("access_token").asString();
		String setCookie = String.join(";", login.getResponseHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
		String refreshToken = setCookie.replaceAll("(?s).*refresh_token=([^;]+).*", "$1");

		UUID customerId = this.jdbc.sql("SELECT id FROM users WHERE lower(email) = lower(:email)")
			.param("email", EMAIL)
			.query(UUID.class)
			.single();

		UUID publisherId = catalog.publisher("Editorial Hygiene " + UUID.randomUUID());
		UUID productId = catalog.product("Manga Hygiene", publisherId)
			.price(2500)
			.status(PublicationStatus.PUBLISHED)
			.insert();
		inventory.stock(productId, 5, 0);
		UUID cartId = carts.cart(customerId);
		carts.line(cartId, productId, 1, 1);

		this.client.get()
			.uri("/api/v1/products?q=" + QUERY_CANARY + "&token=" + TOKEN_CANARY)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
			.header(HttpHeaders.COOKIE, "refresh_token=" + refreshToken)
			.exchange()
			.returnResult(String.class);

		OrderClient orderClient = new OrderClient(this.client);
		EntityExchangeResult<String> placed = orderClient.place(6490, OrderClient.validAddress(), accessToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(OrderClient.json(placed).path("id").asString());
		EntityExchangeResult<String> paid = orderClient.pay(orderId, PAYMENT_TOKEN, accessToken);
		assertThat(paid.getStatus().value()).isEqualTo(202);

		Awaitility.await()
			.atMost(Duration.ofSeconds(6))
			.until(() -> this.spans.all()
				.stream()
				.anyMatch(span -> span.getKind() == SpanKind.CLIENT
						&& String.valueOf(SpanInspector.attr(span, "uri")).contains("/api/v1/webhooks/payments")));

		List<SpanData> recorded = this.spans.all();
		assertThat(recorded).isNotEmpty();

		for (SpanData span : recorded) {
			assertThat(span.getName()).doesNotContain(EMAIL, PASSWORD, PAYMENT_TOKEN, accessToken, refreshToken,
					QUERY_CANARY, TOKEN_CANARY);
			span.getAttributes().forEach((key, value) -> {
				String keyName = key.getKey();
				String stringValue = String.valueOf(value);
				assertThat(keyName).as("Atributo prohibido en span %s", span.getName())
					.isNotEqualTo("http.url")
					.doesNotStartWith("jdbc.params")
					.isNotEqualTo("redis.args");
				assertThat(stringValue).as("Valor sensible en atributo %s de span %s", keyName, span.getName())
					.doesNotContain(EMAIL)
					.doesNotContain(PASSWORD)
					.doesNotContain(PAYMENT_TOKEN)
					.doesNotContain(accessToken)
					.doesNotContain(refreshToken)
					.doesNotContain(QUERY_CANARY)
					.doesNotContain(TOKEN_CANARY)
					.doesNotContain("Bearer ");
			});
			for (EventData event : span.getEvents()) {
				assertThat(event.getAttributes().asMap().toString())
					.doesNotContain(EMAIL, PASSWORD, PAYMENT_TOKEN, accessToken, refreshToken, QUERY_CANARY,
							TOKEN_CANARY);
			}
		}
	}

}

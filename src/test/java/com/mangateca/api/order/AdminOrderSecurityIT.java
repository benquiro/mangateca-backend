package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;

/**
 * 008 US4: solo ADMIN busca, cambia y cancela órdenes; invitado → 401 y CUSTOMER → 403, también con cuerpo inválido
 * (FR-015, SC-004, Constitución V). La orden O (2 × P, total 2000) la crea y paga por HTTP su dueño CUSTOMER.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderSecurityIT {

	private static final String FILTERED_LIST = OrderClient.ADMIN_ORDERS_URI
			+ "?status=PAID&customer=ana&from=2026-11-01&to=2026-11-30";

	private static final String VALID_CANCEL = "{\"status\":\"CANCELLED\",\"expectedStatus\":\"PAID\",\"note\":\"Pedido fraudulento\"}";

	private static final String INVALID_CANCEL = "{\"status\":\"CANCELLED\"}";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private InventoryTestData inventory;

	private String customerToken;

	private UUID product;

	private UUID orderId;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.orders = new OrderTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		carts.clear();
		catalog.clear();
		UUID customer = UUID.randomUUID();
		this.customerToken = this.tokens.token(customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.product = CartTestData.publishedProduct(catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 7);
		carts.line(carts.cart(customer), this.product, 2, 1);
		EntityExchangeResult<String> placed = this.client.place(2000, validAddress(), this.customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		this.orderId = UUID.fromString(json(placed).path("id").asString());
		this.webhooks.payAndConfirm(this.client, this.orderId, "tok_visa", this.customerToken);
	}

	static Stream<Arguments> guestOperations() {
		return Stream.of(Arguments.of("listado con filtros", HttpMethod.GET, null, null),
				Arguments.of("cancelación válida", HttpMethod.PUT, "status", VALID_CANCEL));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("guestOperations")
	@DisplayName("US4 escenario «Invitado intenta gestionar órdenes»: sin token → 401 ProblemDetail")
	void shouldRejectGuest(String label, HttpMethod method, @Nullable String path, @Nullable String body) {
		EntityExchangeResult<String> result = this.client.exchange(method, uri(path), body, null);

		assertProblem(result, 401);
		assertUntouched();
	}

	static Stream<Arguments> customerOperations() {
		return Stream.of(Arguments.of("listado con filtros", HttpMethod.GET, null, null),
				Arguments.of("cancelar O con cuerpo válido", HttpMethod.PUT, "status", VALID_CANCEL),
				Arguments.of("cancelar O con cuerpo inválido", HttpMethod.PUT, "status", INVALID_CANCEL));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("customerOperations")
	@DisplayName("US4 escenario «Cliente intenta gestionar órdenes»: CUSTOMER dueño de O → 403, nunca 400; O, historial, reembolsos y stock sin cambios")
	void shouldRejectCustomer(String label, HttpMethod method, @Nullable String path, @Nullable String body) {
		EntityExchangeResult<String> result = this.client.exchange(method, uri(path), body, this.customerToken);

		assertProblem(result, 403);
		assertUntouched();
	}

	private String uri(@Nullable String path) {
		return path == null ? FILTERED_LIST : OrderClient.ADMIN_ORDERS_URI + "/" + this.orderId + "/" + path;
	}

	private void assertUntouched() {
		assertThat(this.orders.status(this.orderId)).isEqualTo("PAID");
		assertThat(this.orders.statusChanges(this.orderId)).hasSize(2);
		assertThat(this.orders.refunds(this.orderId)).isEmpty();
		assertThat(this.orders.movements(this.product, "RELEASE")).isEmpty();
		assertThat(((Number) this.inventory.findStock(this.product).orElseThrow().get("quantity")).intValue())
			.isEqualTo(5);
	}

	private static void assertProblem(EntityExchangeResult<String> result, int status) {
		assertThat(result.getStatus().value()).isEqualTo(status);
		assertThat(result.getResponseHeaders().getContentType()).isNotNull()
			.satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
		assertThat(json(result).path("status").asInt()).isEqualTo(status);
	}

}

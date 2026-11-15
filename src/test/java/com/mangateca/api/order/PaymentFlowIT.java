package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * US1: flujo completo de cobro asíncrono y notificación firmada sin esperas reales (FR-001…FR-007, FR-028, SC-006).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PaymentFlowIT {

	private static final String EMAIL = "cliente@example.com";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient orders;

	private PaymentNotificationClient webhooks;

	private OrderTestData orderData;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.clock.set(Instant.now());
		this.notificationQueue.drain();
		this.orders = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer, this.clock);
		this.orderData = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.orderData.clear();
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
	}

	@Test
	@DisplayName("US1 escenario 1: pago aceptado (202 PENDING) y confirmación por webhook (200 -> PAID / APPROVED)")
	void shouldAcceptPaymentAsPendingAndConfirmViaWebhook() {
		UUID product = publishedProduct(1500, 5);
		UUID orderId = placeOrder(product, 2);

		EntityExchangeResult<String> accepted = this.orders.pay(orderId, "tok_visa", "idem-flow-1", this.token);
		assertThat(accepted.getStatus().value()).isEqualTo(202);
		JsonNode acceptedBody = json(accepted);
		assertThat(acceptedBody.path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(acceptedBody.path("paymentAttempts")).singleElement().satisfies(attempt -> {
			assertThat(attempt.path("result").asString()).isEqualTo("PENDING");
			assertThat(attempt.path("amount").asLong()).isEqualTo(6990);
			assertThat(attempt.path("gatewayReference").asString()).startsWith("sim_");
		});
		String paymentId = acceptedBody.path("paymentAttempts").get(0).path("gatewayReference").asString();
		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.attempts(orderId)).singleElement().satisfies(row -> {
			assertThat(row.get("result")).isEqualTo("PENDING");
			assertThat(row.get("resolved_at")).isNull();
		});
		assertThat(json(this.orders.get(orderId, this.token)).path("status").asString()).isEqualTo("PENDING_PAYMENT");

		this.clock.advance(Duration.ofSeconds(10));
		List<EntityExchangeResult<String>> delivered = this.webhooks.deliverAll();
		assertThat(delivered).singleElement().satisfies(res -> {
			assertThat(res.getStatus().value()).isEqualTo(200);
			assertThat(res.getResponseBody()).isNullOrEmpty();
		});

		JsonNode confirmed = json(this.orders.get(orderId, this.token));
		assertThat(confirmed.path("status").asString()).isEqualTo("PAID");
		assertThat(confirmed.path("paymentAttempts")).singleElement()
			.satisfies(attempt -> assertThat(attempt.path("result").asString()).isEqualTo("APPROVED"));

		List<Map<String, Object>> attempts = this.orderData.attempts(orderId);
		assertThat(attempts).singleElement().satisfies(row -> {
			assertThat(row.get("result")).isEqualTo("APPROVED");
			assertThat(row.get("resolved_at")).isNotNull();
		});
		UUID attemptId = (UUID) attempts.getFirst().get("id");
		assertThat(this.orderData.notifications(paymentId)).singleElement().satisfies(notification -> {
			assertThat(notification.get("outcome")).isEqualTo("APPLIED");
			assertThat(notification.get("payment_attempt_id")).isEqualTo(attemptId);
		});
		assertThat(stock(product)).isEqualTo(3);
	}

	@Test
	@DisplayName("US1 escenario 2: tok_declined deja la orden PENDING_PAYMENT tras el webhook y permite reintentar")
	void shouldMarkAttemptDeclinedOnWebhookAndAllowRetry() {
		UUID product = publishedProduct(1000, 5);
		UUID orderId = placeOrder(product, 2);

		EntityExchangeResult<String> first = this.orders.pay(orderId, "tok_declined", "idem-decline-1", this.token);
		assertThat(first.getStatus().value()).isEqualTo(202);
		String declinedRef = json(first).path("paymentAttempts").get(0).path("gatewayReference").asString();
		assertThat(this.webhooks.deliverAll()).singleElement()
			.satisfies(res -> assertThat(res.getStatus().value()).isEqualTo(200));

		JsonNode afterDecline = json(this.orders.get(orderId, this.token));
		assertThat(afterDecline.path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(afterDecline.path("paymentAttempts")).singleElement()
			.satisfies(attempt -> assertThat(attempt.path("result").asString()).isEqualTo("DECLINED"));
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("resolved_at")).isNotNull());
		assertThat(this.orderData.notifications(declinedRef)).singleElement()
			.satisfies(row -> assertThat(row.get("outcome")).isEqualTo("APPLIED"));
		assertThat(stock(product)).isEqualTo(3);

		this.clock.advance(Duration.ofMinutes(5));
		EntityExchangeResult<String> retry = this.orders.pay(orderId, "tok_visa", "idem-retry-2", this.token);
		assertThat(retry.getStatus().value()).isEqualTo(202);
		assertThat(this.webhooks.deliverAll()).singleElement()
			.satisfies(res -> assertThat(res.getStatus().value()).isEqualTo(200));

		JsonNode afterRetry = json(this.orders.get(orderId, this.token));
		assertThat(afterRetry.path("status").asString()).isEqualTo("PAID");
		assertThat(afterRetry.path("paymentAttempts")).extracting(node -> node.path("result").asString())
			.containsExactly("DECLINED", "APPROVED");
	}

	@Test
	@DisplayName("US1 escenario 3: segundo intento con otra clave mientras hay un PENDING responde 409 payment-in-progress")
	void shouldRejectDifferentKeyWhilePendingAttemptExists() {
		UUID product = publishedProduct(1000, 5);
		UUID orderId = placeOrder(product, 1);

		EntityExchangeResult<String> first = this.orders.pay(orderId, "tok_pending", "idem-pend-1", this.token);
		assertThat(first.getStatus().value()).isEqualTo(202);

		EntityExchangeResult<String> second = this.orders.pay(orderId, "tok_visa", "idem-pend-2", this.token);
		assertThat(second.getStatus().value()).isEqualTo(409);
		assertThat(json(second).path("type").asString()).isEqualTo("urn:mangateca:problem:payment-in-progress");

		verify(this.gateway, times(1)).charge(any());
		assertThat(this.orderData.attempts(orderId)).hasSize(1);
		assertThat(this.orderData.attempts(orderId).getFirst().get("result")).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("US1 escenario 4: tok_timeout → 503 sin intento registrado ni notificaciones; reintento posterior funciona")
	void shouldLeaveNoAttemptOnGatewayTimeout() {
		UUID product = publishedProduct(1000, 5);
		UUID orderId = placeOrder(product, 1);

		EntityExchangeResult<String> timedOut = this.orders.pay(orderId, "tok_timeout", "idem-timeout-1", this.token);
		assertThat(timedOut.getStatus().value()).isEqualTo(503);
		assertThat(json(timedOut).path("type").asString())
			.isEqualTo("urn:mangateca:problem:payment-gateway-unavailable");
		assertThat(this.orderData.attempts(orderId)).isEmpty();
		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.notificationQueue.drain()).isEmpty();

		EntityExchangeResult<String> retry = this.orders.pay(orderId, "tok_visa", "idem-timeout-2", this.token);
		assertThat(retry.getStatus().value()).isEqualTo(202);
	}

	@Test
	@DisplayName("FR-011: ausencia de cabecera Idempotency-Key → 400 invalid-idempotency-key sin invocar pasarela")
	void shouldRejectMissingIdempotencyKey() {
		UUID product = publishedProduct(1000, 5);
		UUID orderId = placeOrder(product, 1);

		EntityExchangeResult<String> result = this.orders.payWithoutIdempotencyKey(orderId, "tok_visa", this.token);

		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:invalid-idempotency-key");
		verifyNoInteractions(this.gateway);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "key with spaces", "a\tb",
			"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" })
	@DisplayName("FR-011: Idempotency-Key con formato inválido → 400 invalid-idempotency-key sin invocar pasarela")
	void shouldRejectMalformedIdempotencyKey(String badKey) {
		UUID product = publishedProduct(1000, 5);
		UUID orderId = placeOrder(product, 1);

		EntityExchangeResult<String> result = this.orders.pay(orderId, "tok_visa", badKey, this.token);

		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:invalid-idempotency-key");
		verifyNoInteractions(this.gateway);
	}

	private UUID publishedProduct(long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "Manga " + UUID.randomUUID(), price, stock);
	}

	private UUID placeOrder(UUID productId, int quantity) {
		this.carts.line(this.carts.cart(this.customerId), productId, quantity, 1);
		long unitPrice = this.jdbc.sql("SELECT price FROM products WHERE id = :id")
			.param("id", productId)
			.query(Long.class)
			.single();
		EntityExchangeResult<String> placed = this.orders.place(unitPrice * quantity + 3990L, validAddress(),
				this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private int stock(UUID productId) {
		return this.jdbc.sql("SELECT quantity FROM stock_levels WHERE product_id = :id")
			.param("id", productId)
			.query(Integer.class)
			.single();
	}

}

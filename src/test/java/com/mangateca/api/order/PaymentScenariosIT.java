package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.payment.SimulatedNotification;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * US5: escenarios de tokens del simulador sin esperas por tiempo (FR-008, FR-031, SC-006).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PaymentScenariosIT {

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

	@Autowired
	private OrderExpirationService expirationService;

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
	@DisplayName("US5-1: tok_declined → 202 PENDING y tras notificación intento DECLINED con orden PENDING_PAYMENT")
	void shouldDeclineWithTokDeclined() {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);

		assertThat(this.orders.pay(orderId, "tok_declined", "idem-s1", this.token).getStatus().value()).isEqualTo(202);
		this.webhooks.deliverAll().forEach(r -> assertThat(r.getStatus().value()).isEqualTo(200));

		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("DECLINED"));
	}

	@Test
	@DisplayName("US5-2: tok_timeout → 503 sin intento y orden PENDING_PAYMENT")
	void shouldFailWith503OnTokTimeout() {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);

		EntityExchangeResult<String> result = this.orders.pay(orderId, "tok_timeout", "idem-s2", this.token);

		assertThat(result.getStatus().value()).isEqualTo(503);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:payment-gateway-unavailable");
		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.attempts(orderId)).isEmpty();
	}

	@Test
	@DisplayName("US5-3: tok_pending → intento PENDING sin notificación; al vencer el plazo expira y devuelve el stock")
	void shouldStayPendingUntilExpiredOnTokPending() {
		UUID productId = publishedProduct(1500, 4);
		UUID orderId = placedOrder(productId, 2);
		assertThat(stock(productId)).isEqualTo(2);

		assertThat(this.orders.pay(orderId, "tok_pending", "idem-s3", this.token).getStatus().value()).isEqualTo(202);
		assertThat(this.notificationQueue.drain()).isEmpty();
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("PENDING"));

		this.clock.advance(Duration.ofMinutes(31));
		assertThat(this.expirationService.expireDue()).isEqualTo(1);
		assertThat(this.orderData.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orderData.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(stock(productId)).isEqualTo(4);
	}

	@Test
	@DisplayName("US5-4: tok_duplicate_webhook encola 2 notificaciones → APPLIED + DUPLICATE y orden PAID")
	void shouldDeliverDuplicateWebhooksOnTokDuplicateWebhook() {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);

		assertThat(this.orders.pay(orderId, "tok_duplicate_webhook", "idem-s4", this.token).getStatus().value())
			.isEqualTo(202);
		List<SimulatedNotification> pending = this.notificationQueue.drain();
		assertThat(pending).hasSize(2);
		pending.forEach(n -> assertThat(this.webhooks.deliver(n).getStatus().value()).isEqualTo(200));

		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
	}

	@Test
	@DisplayName("US5-5: cualquier otro token distinto de los reservados se aprueba al entregar la notificación")
	void shouldApproveAnyOtherToken() {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);

		assertThat(this.orders.pay(orderId, "tok_amex_sandbox", "idem-s5", this.token).getStatus().value())
			.isEqualTo(202);
		this.webhooks.deliverAll().forEach(r -> assertThat(r.getStatus().value()).isEqualTo(200));

		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
	}

	// --- helpers ---

	private UUID publishedProduct(long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "Manga " + UUID.randomUUID(), price, stock);
	}

	private UUID placedOrder(UUID productId, int quantity) {
		UUID cartId = this.jdbc.sql("SELECT id FROM carts WHERE customer_id = :c")
			.param("c", this.customerId)
			.query(UUID.class)
			.optional()
			.orElseGet(() -> this.carts.cart(this.customerId));
		this.carts.line(cartId, productId, quantity, 1);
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

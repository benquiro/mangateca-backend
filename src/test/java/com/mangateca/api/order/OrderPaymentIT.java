package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import tools.jackson.databind.JsonNode;

/** US2: pagar la orden con la pasarela simulada (FR-008…FR-011, FR-014, FR-015; SC-004). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderPaymentIT {

	private static final String EMAIL = "cliente@example.com";

	private static final String STATUS_CONFLICT = "urn:mangateca:problem:order-status-conflict";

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

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.orders.clear();
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
	}

	@Test
	@DisplayName("US2 escenario: Pago aprobado → 202 + notificación → PAID, un intento APPROVED por el total y el stock no cambia")
	void shouldPayPendingOrder() {
		UUID p1 = published(1050, 5);
		UUID p2 = published(300, 5);
		UUID orderId = seededOrder(OrderStatus.PENDING_PAYMENT, p1, 2, 1050, p2, 3, 300);
		long movementsBefore = this.inventory.countMovements(p1) + this.inventory.countMovements(p2);

		EntityExchangeResult<String> accepted = this.webhooks.payAndConfirm(this.client, orderId, "tok_visa",
				this.token);

		assertThat(accepted.getStatus().value()).isEqualTo(202);
		JsonNode order = json(this.client.get(orderId, this.token));
		assertThat(order.path("status").asString()).isEqualTo("PAID");
		assertThat(order.path("paymentAttempts")).singleElement().satisfies(attempt -> {
			assertThat(attempt.path("result").asString()).isEqualTo("APPROVED");
			assertThat(attempt.path("amount").asLong()).isEqualTo(3000);
			assertThat(attempt.path("gatewayReference").asString()).startsWith("sim_");
		});
		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(this.orders.attempts(orderId)).singleElement().satisfies(attempt -> {
			assertThat(attempt.get("result")).isEqualTo("APPROVED");
			assertThat(((Number) attempt.get("amount")).longValue()).isEqualTo(3000);
		});
		assertThat(stock(p1)).isEqualTo(5);
		assertThat(stock(p2)).isEqualTo(5);
		assertThat(this.inventory.countMovements(p1) + this.inventory.countMovements(p2)).isEqualTo(movementsBefore);
	}

	@Test
	@DisplayName("US2 escenario: Pago rechazado → 202 + notificación → sigue PENDING_PAYMENT, intento DECLINED y stock apartado")
	void shouldRecordDeclinedPayment() {
		UUID product = published(1000, 5);
		UUID orderId = placedOrder(product, 2);

		EntityExchangeResult<String> result = this.webhooks.payAndConfirm(this.client, orderId, "tok_declined",
				this.token);

		assertThat(result.getStatus().value()).isEqualTo(202);
		assertThat(this.orders.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orders.attempts(orderId)).singleElement()
			.satisfies(attempt -> assertThat(attempt.get("result")).isEqualTo("DECLINED"));
		assertThat(stock(product)).isEqualTo(3);
		assertThat(this.orders.movements(product, "RELEASE")).isEmpty();
	}

	@Test
	@DisplayName("US2 escenario: Reintentar después de un rechazo y antes del plazo → PAID con dos intentos")
	void shouldPayAfterDeclinedAttempt() {
		UUID product = published(1000, 5);
		UUID orderId = placedOrder(product, 1);

		this.webhooks.payAndConfirm(this.client, orderId, "tok_declined", this.token);
		this.mutableClock.advance(Duration.ofMinutes(5));
		EntityExchangeResult<String> result = this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.token);

		assertThat(result.getStatus().value()).isEqualTo(202);
		assertThat(json(this.client.get(orderId, this.token)).path("status").asString()).isEqualTo("PAID");
		assertThat(json(this.client.get(orderId, this.token)).path("paymentAttempts")).hasSize(2);
		assertThat(this.orders.attempts(orderId)).extracting(attempt -> attempt.get("result"))
			.containsExactly("DECLINED", "APPROVED");
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = OrderStatus.class, names = { "PAID", "CANCELLED", "SHIPPED" })
	@DisplayName("US2 escenario: Pagar una orden que ya no está pendiente → 409 order-status-conflict sin invocar la pasarela")
	void shouldRejectPaymentOfNonPendingOrder(OrderStatus status) {
		UUID product = published(1000, 5);
		UUID orderId = seededOrder(status, product, 1, 1000, null, 0, 0);
		String statusBefore = this.orders.status(orderId);
		int attemptsBefore = this.orders.attempts(orderId).size();

		EntityExchangeResult<String> result = this.client.pay(orderId, "tok_visa", this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo(statusBefore);
		assertThat(this.orders.attempts(orderId)).hasSize(attemptsBefore);
		verify(this.gateway, never()).charge(any());
	}

	@Test
	@DisplayName("US2 escenario: Pagar después de la fecha límite → 409, la orden expira (EXPIRED) y el stock vuelve con RELEASE")
	void shouldExpireOverdueOrderOnPayment() {
		UUID product = published(1000, 5);
		UUID orderId = placedOrder(product, 2);
		this.mutableClock.advance(Duration.ofMinutes(30));

		EntityExchangeResult<String> result = this.client.pay(orderId, "tok_visa", this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(this.orders.attempts(orderId)).isEmpty();
		assertThat(stock(product)).isEqualTo(5);
		assertThat(this.orders.movements(product, "RELEASE")).singleElement().satisfies(movement -> {
			assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2);
			assertThat(movement.get("order_id")).isEqualTo(orderId);
			assertThat(movement.get("admin_id")).isNull();
		});
		verify(this.gateway, never()).charge(any());
	}

	@Test
	@DisplayName("FR-025: pagar una orden inexistente responde 404")
	void shouldReturnNotFoundForMissingOrder() {
		EntityExchangeResult<String> result = this.client.pay(UUID.randomUUID(), "tok_visa", this.token);

		assertThat(result.getStatus().value()).isEqualTo(404);
		verify(this.gateway, never()).charge(any());
	}

	@Test
	@DisplayName("FR-010: ningún intento guarda el token de pago")
	void shouldNeverStorePaymentToken() {
		UUID product = published(1000, 5);
		UUID orderId = placedOrder(product, 1);
		String declined = "tok_declined";
		String approved = "tok_visa_" + UUID.randomUUID();

		this.webhooks.payAndConfirm(this.client, orderId, declined, this.token);
		EntityExchangeResult<String> result = this.webhooks.payAndConfirm(this.client, orderId, approved, this.token);

		assertThat(result.getResponseBody()).doesNotContain(approved).doesNotContain("paymentToken");
		List<Map<String, Object>> attempts = this.orders.attempts(orderId);
		assertThat(attempts).hasSize(2);
		for (Map<String, Object> attempt : attempts) {
			assertThat(attempt.keySet()).noneMatch(column -> column.toLowerCase().contains("token"));
			assertThat(attempt.values()).noneMatch(value -> value != null
					&& (value.toString().contains(approved) || value.toString().contains(declined)));
		}
	}

	// --- helpers ---

	/** Orden creada por HTTP desde el carrito: descuenta el stock (escenarios que afirman stock). */
	private UUID placedOrder(UUID productId, int quantity) {
		this.carts.line(this.carts.cart(this.customerId), productId, quantity, 1);
		EntityExchangeResult<String> placed = this.client.place(1000L * quantity + 3990L, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	/** Orden insertada por JDBC (sin tocar el stock) con una o dos líneas; {@code second} {@code null} = una línea. */
	private UUID seededOrder(OrderStatus status, UUID first, int firstQuantity, long firstPrice, @Nullable UUID second,
			int secondQuantity, long secondPrice) {
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		Map<UUID, Long> prices = new LinkedHashMap<>();
		quantities.put(first, firstQuantity);
		prices.put(first, firstPrice);
		if (second != null) {
			quantities.put(second, secondQuantity);
			prices.put(second, secondPrice);
		}
		return this.orders.order(this.customerId, EMAIL, status, this.mutableClock.instant(), quantities, prices);
	}

	private UUID published(long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), price, stock);
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

}

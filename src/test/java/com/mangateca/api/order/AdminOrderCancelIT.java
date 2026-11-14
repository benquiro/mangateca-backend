package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import tools.jackson.databind.JsonNode;

/**
 * 008 US1: el administrador cancela órdenes PENDING_PAYMENT o PAID con nota y {@code expectedStatus}; el stock vuelve
 * una sola vez y una orden pagada se reembolsa por el total (FR-001, FR-002, FR-005, FR-006, FR-011, FR-013).
 * Productos P y Q a 1000 con stock 7 y 4; la orden 2 × P + 1 × Q (total 3000) se crea y paga por HTTP.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderCancelIT {

	private static final String ADMIN_EMAIL = "x-admin@example.com";

	private static final String NOTE = "Pedido fraudulento";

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

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CartTestData carts;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private String adminToken;

	private UUID customer;

	private String customerToken;

	private UUID productP;

	private UUID productQ;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.orders = new OrderTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		this.carts.clear();
		this.catalog.clear();
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), ADMIN_EMAIL);
		this.customer = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.productP = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 7);
		this.productQ = CartTestData.publishedProduct(this.catalog, this.inventory, "Q " + UUID.randomUUID(), 1000, 4);
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = OrderStatus.class, names = { "PENDING_PAYMENT", "PAID" })
	@DisplayName("US1 escenario «Cancelar una orden cancelable»: 200 CANCELLED/ADMIN, stock P = 7 y Q = 4, historial con autor y nota y un RELEASE por producto")
	void shouldCancelCancellableOrder(OrderStatus status) {
		UUID orderId = placedOrder(status);
		assertThat(stock(this.productP)).isEqualTo(5);
		assertThat(stock(this.productQ)).isEqualTo(3);
		Instant changedAt = this.mutableClock.instant();

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, status.name(), NOTE, this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.path("status").asString()).isEqualTo("CANCELLED");
		assertThat(order.path("cancellationReason").asString()).isEqualTo("ADMIN");
		JsonNode history = order.path("statusHistory");
		JsonNode last = history.get(history.size() - 1);
		assertThat(last.path("status").asString()).isEqualTo("CANCELLED");
		assertThat(last.path("cancellationReason").asString()).isEqualTo("ADMIN");
		assertThat(last.path("adminEmail").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(last.path("note").asString()).isEqualTo(NOTE);
		assertThat(Instant.parse(last.path("changedAt").asString())).isCloseTo(changedAt, within(1, ChronoUnit.MILLIS));
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("ADMIN");
		assertThat(stock(this.productP)).isEqualTo(7);
		assertThat(stock(this.productQ)).isEqualTo(4);
		assertSingleRelease(this.productP, orderId, 2);
		assertSingleRelease(this.productQ, orderId, 1);
	}

	@Test
	@DisplayName("US1 escenario «Cancelar una orden pagada reembolsa el pago»: refund por 3000 asociado al pago aprobado y stock devuelto")
	void shouldRefundPaidOrder() {
		UUID orderId = placedOrder(OrderStatus.PAID);
		String paymentReference = (String) this.orders.attempts(orderId).getFirst().get("gateway_reference");

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PAID", NOTE, this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode refund = json(result).path("refund");
		assertThat(refund.path("amount").asLong()).isEqualTo(6990);
		assertThat(refund.path("paymentGatewayReference").asString()).isEqualTo(paymentReference);
		assertThat(refund.path("gatewayReference").asString()).isNotBlank();
		assertThat(refund.path("refundedAt").asString()).isNotBlank();
		assertThat(this.orders.refunds(orderId)).singleElement().satisfies(row -> {
			assertThat(((Number) row.get("amount")).longValue()).isEqualTo(6990);
			assertThat(row.get("gateway_reference")).isEqualTo(refund.path("gatewayReference").asString());
		});
		assertThat(stock(this.productP)).isEqualTo(7);
		assertThat(stock(this.productQ)).isEqualTo(4);
	}

	@Test
	@DisplayName("US1 escenario «Cancelar una orden pendiente no genera reembolso»: refund null y ninguna fila en refunds")
	void shouldNotRefundPendingOrder() {
		UUID orderId = placedOrder(OrderStatus.PENDING_PAYMENT);

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE,
				this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.has("refund")).isTrue();
		assertThat(order.path("refund").isNull()).isTrue();
		assertThat(this.orders.refunds(orderId)).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = OrderStatus.class, names = { "SHIPPED", "DELIVERED", "CANCELLED" })
	@DisplayName("US1 escenario «Cancelar una orden no cancelable»: 409 order-status-conflict; estado, historial y stock sin cambios")
	void shouldRejectNotCancellableOrder(OrderStatus status) {
		UUID orderId = this.orders.order(this.customer, "ana@example.com", status, this.mutableClock.instant(),
				Map.of(this.productP, 2), Map.of(this.productP, 1000L));
		int history = this.orders.statusChanges(orderId).size();

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PAID", NOTE, this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo(status.name());
		assertThat(this.orders.statusChanges(orderId)).hasSize(history);
		assertThat(stock(this.productP)).isEqualTo(7);
		assertThat(this.orders.movements(this.productP, "RELEASE")).isEmpty();
		assertThat(this.orders.refunds(orderId)).isEmpty();
	}

	@Test
	@DisplayName("US1 escenario «El cliente ve la cancelación de la tienda»: CANCELLED, ADMIN, la nota y el reembolso, sin adminEmail")
	void shouldShowStoreCancellationToCustomer() {
		UUID orderId = placedOrder(OrderStatus.PAID);
		assertThat(this.client.adminCancel(orderId, "PAID", NOTE, this.adminToken).getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> result = this.client.get(orderId, this.customerToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.path("status").asString()).isEqualTo("CANCELLED");
		assertThat(order.path("cancellationReason").asString()).isEqualTo("ADMIN");
		JsonNode history = order.path("statusHistory");
		assertThat(history.get(history.size() - 1).path("note").asString()).isEqualTo(NOTE);
		assertThat(order.path("refund").path("amount").asLong()).isEqualTo(6990);
		assertThat(order.path("refund").path("refundedAt").asString()).isNotBlank();
		assertThat(result.getResponseBody()).doesNotContain("adminEmail").doesNotContain(ADMIN_EMAIL);
	}

	// --- casos borde ---

	@Test
	@DisplayName("US1 «Cancelar sin nota»: 400 en note y en BD estado, historial, reembolsos y stock sin cambios")
	void shouldNotChangeAnythingWhenNoteIsMissing() {
		UUID orderId = placedOrder(OrderStatus.PENDING_PAYMENT);
		int history = this.orders.statusChanges(orderId).size();

		EntityExchangeResult<String> result = this.client.adminUpdateStatus(orderId,
				"{\"status\":\"CANCELLED\",\"expectedStatus\":\"PENDING_PAYMENT\"}", this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(json(result).path("errors").findValuesAsString("field")).contains("note");
		assertUntouchedPendingOrder(orderId, history);
	}

	@Test
	@DisplayName("Edge Cases: expectedStatus PAID sobre una orden PENDING_PAYMENT → 409 sin cambios")
	void shouldRejectStaleExpectedStatus() {
		UUID orderId = placedOrder(OrderStatus.PENDING_PAYMENT);
		int history = this.orders.statusChanges(orderId).size();

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PAID", NOTE, this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertUntouchedPendingOrder(orderId, history);
	}

	@Test
	@DisplayName("Edge Cases / FR-006: cancelar tras la fecha límite → 409; la orden queda CANCELLED/EXPIRED y el stock vuelve una vez")
	void shouldExpireOverdueOrderInsteadOfCancelling() {
		UUID orderId = placedOrder(OrderStatus.PENDING_PAYMENT);
		this.mutableClock.advance(Duration.ofMinutes(31));

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE,
				this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(this.orders.statusChanges(orderId).getLast().get("admin_id")).isNull();
		assertThat(stock(this.productP)).isEqualTo(7);
		assertThat(stock(this.productQ)).isEqualTo(4);
		assertSingleRelease(this.productP, orderId, 2);
		assertSingleRelease(this.productQ, orderId, 1);
	}

	@Test
	@DisplayName("Edge Cases: un producto despublicado tras la compra recupera su stock igual")
	void shouldReleaseStockOfUnpublishedProduct() {
		UUID orderId = placedOrder(OrderStatus.PAID);
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", this.productP).update();

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PAID", NOTE, this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(stock(this.productP)).isEqualTo(7);
		assertSingleRelease(this.productP, orderId, 2);
	}

	@Test
	@DisplayName("Edge Cases: cancelar una orden inexistente responde 404")
	void shouldReturnNotFoundForMissingOrder() {
		EntityExchangeResult<String> result = this.client.adminCancel(UUID.randomUUID(), "PAID", NOTE,
				this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(404);
	}

	// --- helpers ---

	/** Orden 2 × P + 1 × Q creada por HTTP como CUSTOMER y, si {@code status} es PAID, pagada por HTTP. */
	private UUID placedOrder(OrderStatus status) {
		UUID cart = this.carts.cart(this.customer);
		this.carts.line(cart, this.productP, 2, 1);
		this.carts.line(cart, this.productQ, 1, 2);
		EntityExchangeResult<String> placed = this.client.place(6990, validAddress(), this.customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());
		if (status == OrderStatus.PAID) {
			this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.customerToken);
		}
		return orderId;
	}

	private void assertUntouchedPendingOrder(UUID orderId, int history) {
		assertThat(this.orders.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orders.statusChanges(orderId)).hasSize(history);
		assertThat(this.orders.refunds(orderId)).isEmpty();
		assertThat(stock(this.productP)).isEqualTo(5);
		assertThat(stock(this.productQ)).isEqualTo(3);
		assertThat(this.orders.movements(this.productP, "RELEASE")).isEmpty();
	}

	private void assertSingleRelease(UUID productId, UUID orderId, int quantity) {
		assertThat(this.orders.movements(productId, "RELEASE")).singleElement().satisfies(movement -> {
			assertThat(movement.get("order_id")).isEqualTo(orderId);
			assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(quantity);
		});
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

}

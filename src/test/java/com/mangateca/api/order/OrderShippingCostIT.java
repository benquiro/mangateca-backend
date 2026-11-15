package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/** US1 (029): cálculo, congelamiento, cobro, reembolso y exposición del costo de envío (FR-002..FR-007; SC-001, SC-002, SC-007). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderShippingCostIT {

	private static final String EMAIL = "cliente@example.com";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private OrderExpirationService expirationService;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient ordersClient;

	private CartClient cartClient;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String customerToken;

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.parse("2026-11-14T12:00:00Z"));
		this.notificationQueue.drain();
		this.ordersClient = new OrderClient(this.restClient);
		this.cartClient = new CartClient(this.restClient);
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
		this.customerToken = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

	@Test
	@DisplayName("US1-1: carrito bajo el umbral muestra tarifa plana, total con envío y cuánto falta")
	void shouldCalculateShippingBelowThresholdInCart() {
		UUID product = published(10_000, 5);
		this.carts.line(this.carts.cart(this.customerId), product, 2, 1);

		JsonNode cart = json(this.cartClient.get(this.customerToken));

		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(20_000L);
		assertThat(cart.path("shippingCost").asLong()).isEqualTo(3_990L);
		assertThat(cart.path("total").asLong()).isEqualTo(23_990L);
		assertThat(cart.path("missingForFreeShipping").asLong()).isEqualTo(30_000L);
	}

	@Test
	@DisplayName("US1-2: carrito vacío, solo no disponibles y mixto excluyen líneas no disponibles del envío y del umbral")
	void shouldExcludeUnavailableLinesAndZeroCartFromShipping() {
		JsonNode empty = json(this.cartClient.get(this.customerToken));
		assertThat(empty.path("productsSubtotal").asLong()).isZero();
		assertThat(empty.path("shippingCost").asLong()).isZero();
		assertThat(empty.path("total").asLong()).isZero();
		assertThat(empty.path("missingForFreeShipping").asLong()).isEqualTo(50_000L);

		UUID outOfStock = published(45_000, 0);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, outOfStock, 1, 1);

		JsonNode allUnavailable = json(this.cartClient.get(this.customerToken));
		assertThat(allUnavailable.path("productsSubtotal").asLong()).isZero();
		assertThat(allUnavailable.path("shippingCost").asLong()).isZero();
		assertThat(allUnavailable.path("total").asLong()).isZero();
		assertThat(allUnavailable.path("missingForFreeShipping").asLong()).isEqualTo(50_000L);

		UUID available = published(10_000, 3);
		this.carts.line(cartId, available, 1, 2);

		JsonNode mixed = json(this.cartClient.get(this.customerToken));
		assertThat(mixed.path("productsSubtotal").asLong()).isEqualTo(10_000L);
		assertThat(mixed.path("shippingCost").asLong()).isEqualTo(3_990L);
		assertThat(mixed.path("total").asLong()).isEqualTo(13_990L);
		assertThat(mixed.path("missingForFreeShipping").asLong()).isEqualTo(40_000L);
	}

	@Test
	@DisplayName("US1-3: checkout congela productsSubtotal, shippingCost y total en respuesta y BD; sin envío responde 409")
	void shouldFreezeShippingOnOrderPlaceAndRejectSubtotalOnlyExpectedTotal() {
		UUID product = published(10_000, 5);
		this.carts.line(this.carts.cart(this.customerId), product, 2, 1);

		EntityExchangeResult<String> rejected = this.ordersClient.place(20_000L, validAddress(), this.customerToken);
		assertThat(rejected.getStatus().value()).isEqualTo(409);
		assertThat(json(rejected).path("type").asString()).isEqualTo("urn:mangateca:problem:order-total-changed");
		assertThat(this.orders.countOrders()).isZero();
		assertThat(stock(product)).isEqualTo(5);

		EntityExchangeResult<String> created = this.ordersClient.place(23_990L, validAddress(), this.customerToken);
		assertThat(created.getStatus().value()).isEqualTo(201);
		JsonNode body = json(created);
		assertThat(body.path("productsSubtotal").asLong()).isEqualTo(20_000L);
		assertThat(body.path("shippingCost").asLong()).isEqualTo(3_990L);
		assertThat(body.path("total").asLong()).isEqualTo(23_990L);

		UUID orderId = UUID.fromString(body.path("id").asString());
		Map<String, Object> row = this.jdbc
			.sql("SELECT products_subtotal, shipping_cost, total FROM orders WHERE id = :id")
			.param("id", orderId)
			.query()
			.singleRow();
		assertThat(((Number) row.get("products_subtotal")).longValue()).isEqualTo(20_000L);
		assertThat(((Number) row.get("shipping_cost")).longValue()).isEqualTo(3_990L);
		assertThat(((Number) row.get("total")).longValue()).isEqualTo(23_990L);
	}

	@Test
	@DisplayName("US1-4: carrito >= umbral (inclusivo 50.000) tiene envío 0 y la orden se crea con shippingCost 0")
	void shouldApplyFreeShippingAtInclusiveThreshold() {
		UUID product = published(25_000, 5);
		this.carts.line(this.carts.cart(this.customerId), product, 2, 1);

		JsonNode cart = json(this.cartClient.get(this.customerToken));
		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(50_000L);
		assertThat(cart.path("shippingCost").asLong()).isZero();
		assertThat(cart.path("total").asLong()).isEqualTo(50_000L);
		assertThat(cart.path("missingForFreeShipping").asLong()).isZero();

		EntityExchangeResult<String> created = this.ordersClient.place(50_000L, validAddress(), this.customerToken);
		assertThat(created.getStatus().value()).isEqualTo(201);
		JsonNode order = json(created);
		assertThat(order.path("productsSubtotal").asLong()).isEqualTo(50_000L);
		assertThat(order.path("shippingCost").asLong()).isZero();
		assertThat(order.path("total").asLong()).isEqualTo(50_000L);
	}

	@Test
	@DisplayName("US1-5: el pago cobra el total incluyendo envío en PaymentGateway.charge")
	void shouldChargeOrderTotalIncludingShipping() {
		UUID product = published(10_000, 5);
		UUID orderId = placedOrder(product, 2, 23_990L);

		EntityExchangeResult<String> result = this.webhooks.payAndConfirm(this.ordersClient, orderId, "tok_visa",
				this.customerToken);
		assertThat(result.getStatus().value()).isEqualTo(202);

		verify(this.gateway)
			.charge(argThat(req -> req.orderId().equals(orderId) && req.amount().compareTo(new BigDecimal("23990")) == 0));
		assertThat(this.orders.attempts(orderId)).singleElement()
			.satisfies(attempt -> assertThat(((Number) attempt.get("amount")).longValue()).isEqualTo(23_990L));
	}

	@Test
	@DisplayName("US1-6: cancelación admin y aprobación tardía reembolsan el total incluyendo envío")
	void shouldRefundTotalIncludingShippingOnAdminCancelAndLateApproval() {
		UUID p1 = published(10_000, 5);
		UUID paidOrder = placedOrder(p1, 2, 23_990L);
		this.webhooks.payAndConfirm(this.ordersClient, paidOrder, "tok_visa", this.customerToken);

		EntityExchangeResult<String> cancelled = this.ordersClient.adminCancel(paidOrder, "PAID", "Sin cobertura",
				this.adminToken);
		assertThat(cancelled.getStatus().value()).isEqualTo(200);
		assertThat(this.orders.refunds(paidOrder)).singleElement().satisfies(refund -> {
			assertThat(refund.get("reason")).isEqualTo("ADMIN_CANCELLATION");
			assertThat(((Number) refund.get("amount")).longValue()).isEqualTo(23_990L);
		});

		UUID p2 = published(10_000, 5);
		UUID expiredOrder = placedOrder(p2, 2, 23_990L);
		EntityExchangeResult<String> initiated = this.ordersClient.pay(expiredOrder, "tok_visa", this.customerToken);
		assertThat(initiated.getStatus().value()).isEqualTo(202);
		String paymentId = (String) this.orders.attempts(expiredOrder).getFirst().get("gateway_reference");
		this.mutableClock.advance(Duration.ofMinutes(31));
		assertThat(this.expirationService.expireDue()).isEqualTo(1);
		this.notificationQueue.drain();
		EntityExchangeResult<String> webhook = this.webhooks.postSigned(paymentId, "req-late-shipping");
		assertThat(webhook.getStatus().value()).isEqualTo(200);
		assertThat(this.orders.refunds(expiredOrder)).singleElement().satisfies(refund -> {
			assertThat(refund.get("reason")).isEqualTo("LATE_APPROVAL");
			assertThat(((Number) refund.get("amount")).longValue()).isEqualTo(23_990L);
		});
	}

	@Test
	@DisplayName("US1-7 y US1-8: vistas de detalle y listados usan el shippingCost congelado (incluido 0 de órdenes previas)")
	void shouldExposeFrozenAndLegacyShippingCostInClientAndAdminViews() {
		UUID p1 = UUID.randomUUID();
		UUID frozenOrder = this.orders.order(this.customerId, EMAIL, OrderStatus.PAID,
				this.mutableClock.instant().minusSeconds(60), Map.of(p1, 1), Map.of(p1, 10_000L), 2_500L);
		UUID legacyOrder = this.orders.order(this.customerId, EMAIL, OrderStatus.PAID, this.mutableClock.instant(),
				Map.of(p1, 1), Map.of(p1, 12_000L));

		JsonNode frozenCustomerDetail = json(this.ordersClient.get(frozenOrder, this.customerToken));
		JsonNode frozenAdminDetail = json(this.ordersClient.adminGet(frozenOrder, this.adminToken));
		assertMoney(frozenCustomerDetail, 10_000L, 2_500L, 12_500L);
		assertMoney(frozenAdminDetail, 10_000L, 2_500L, 12_500L);

		JsonNode legacyCustomerDetail = json(this.ordersClient.get(legacyOrder, this.customerToken));
		JsonNode legacyAdminDetail = json(this.ordersClient.adminGet(legacyOrder, this.adminToken));
		assertMoney(legacyCustomerDetail, 12_000L, 0L, 12_000L);
		assertMoney(legacyAdminDetail, 12_000L, 0L, 12_000L);

		JsonNode customerList = json(this.ordersClient.list("", this.customerToken)).path("content");
		JsonNode adminList = json(this.ordersClient.adminList("", this.adminToken)).path("content");
		assertThat(customerList).hasSize(2);
		assertMoney(itemById(customerList, frozenOrder), 10_000L, 2_500L, 12_500L);
		assertMoney(itemById(customerList, legacyOrder), 12_000L, 0L, 12_000L);
		assertThat(adminList).hasSize(2);
		assertMoney(itemById(adminList, frozenOrder), 10_000L, 2_500L, 12_500L);
		assertMoney(itemById(adminList, legacyOrder), 12_000L, 0L, 12_000L);
	}

	private UUID published(long price, int stock) {
		UUID publisherId = this.catalog.publisher("Editorial " + UUID.randomUUID());
		UUID productId = this.catalog.product("Manga " + UUID.randomUUID(), publisherId)
			.status(PublicationStatus.PUBLISHED)
			.price(price)
			.insert();
		this.inventory.stock(productId, stock, 0);
		return productId;
	}

	private UUID placedOrder(UUID productId, int quantity, long expectedTotal) {
		EntityExchangeResult<String> added = this.cartClient.add(productId, quantity, this.customerToken);
		assertThat(added.getStatus().value()).isEqualTo(200);
		EntityExchangeResult<String> placed = this.ordersClient.place(expectedTotal, validAddress(), this.customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

	private static JsonNode itemById(JsonNode content, UUID orderId) {
		String expected = orderId.toString();
		for (JsonNode node : content) {
			if (expected.equals(node.path("id").asString())) {
				return node;
			}
		}
		throw new AssertionError("No se encontró la orden " + expected + " en el listado");
	}

	private static void assertMoney(JsonNode node, long subtotal, long shipping, long total) {
		assertThat(node.path("productsSubtotal").asLong()).isEqualTo(subtotal);
		assertThat(node.path("shippingCost").asLong()).isEqualTo(shipping);
		assertThat(node.path("total").asLong()).isEqualTo(total);
	}

}

package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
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
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;

/** US4: el cliente cancela su orden pendiente y el stock vuelve (FR-013, FR-014, FR-015, FR-022; SC-003). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderCancelIT {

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

	private OrderClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.client = new OrderClient(this.restClient);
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
	@DisplayName("US4 escenario: Cancelar una orden pendiente → 200 CANCELLED/CUSTOMER, stock 3 → 5 con un RELEASE y el cambio en el historial")
	void shouldCancelPendingOrder() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 2);
		assertThat(stock(product)).isEqualTo(3);

		EntityExchangeResult<String> result = this.client.cancel(orderId, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.path("status").asString()).isEqualTo("CANCELLED");
		assertThat(order.path("cancellationReason").asString()).isEqualTo("CUSTOMER");
		assertThat(order.path("statusHistory")).hasSize(2);
		assertThat(order.path("statusHistory").get(1).path("status").asString()).isEqualTo("CANCELLED");
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("CUSTOMER");
		assertThat(stock(product)).isEqualTo(5);
		assertThat(this.orders.movements(product, "RELEASE")).singleElement().satisfies(movement -> {
			assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2);
			assertThat(movement.get("order_id")).isEqualTo(orderId);
		});
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = OrderStatus.class, names = { "PAID", "SHIPPED", "CANCELLED" })
	@DisplayName("US4 escenario: Cancelar una orden que no está pendiente → 409 order-status-conflict, stock y movimientos sin cambios")
	void shouldRejectCancellationOfNonPendingOrder(OrderStatus status) {
		UUID product = published(5);
		UUID orderId = this.orders.order(this.customerId, EMAIL, status, this.mutableClock.instant(),
				Map.of(product, 1), Map.of(product, 1000L));
		long movementsBefore = this.inventory.countMovements(product);

		EntityExchangeResult<String> result = this.client.cancel(orderId, this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo(status.name());
		assertThat(stock(product)).isEqualTo(5);
		assertThat(this.inventory.countMovements(product)).isEqualTo(movementsBefore);
	}

	@Test
	@DisplayName("FR-014: cancelar después de la fecha límite → 409 y la orden queda CANCELLED/EXPIRED con su stock devuelto")
	void shouldExpireOverdueOrderOnCancel() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 2);
		this.mutableClock.advance(Duration.ofMinutes(30));

		EntityExchangeResult<String> result = this.client.cancel(orderId, this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(stock(product)).isEqualTo(5);
		assertThat(this.orders.movements(product, "RELEASE")).hasSize(1);
	}

	@Test
	@DisplayName("Edge Cases: el stock se devuelve aunque el producto ya no esté publicado")
	void shouldReleaseStockOfUnpublishedProduct() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 2);
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", product).update();

		EntityExchangeResult<String> result = this.client.cancel(orderId, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(stock(product)).isEqualTo(5);
		assertThat(this.orders.movements(product, "RELEASE")).hasSize(1);
	}

	@Test
	@DisplayName("FR-025: cancelar una orden de otro cliente responde 404 y no la modifica")
	void shouldNotCancelOtherCustomersOrder() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 1);
		String other = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), "otro@example.com");

		EntityExchangeResult<String> result = this.client.cancel(orderId, other);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(this.orders.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(stock(product)).isEqualTo(4);
	}

	// --- helpers ---

	/** Orden creada por HTTP desde el carrito: descuenta el stock. */
	private UUID placedOrder(UUID productId, int quantity) {
		this.carts.line(this.carts.cart(this.customerId), productId, quantity, 1);
		EntityExchangeResult<String> placed = this.client.place(1000L * quantity + 3990L, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private UUID published(int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, stock);
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

}

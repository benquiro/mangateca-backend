package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;

/** US1: crear la orden desde el carrito (FR-001…FR-007, FR-026; SC-002). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderPlaceIT {

	private static final String EMAIL = "cliente@example.com";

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
	@DisplayName("US1 escenario: Crear una orden desde un carrito comprable descuenta el stock y vacía el carrito")
	void shouldPlaceOrderFromPurchasableCart() {
		UUID p1 = published("One Piece Vol. 1", 1050, 5);
		UUID p2 = published("Naruto Vol. 1", 300, 5);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, p1, 2, 1);
		this.carts.line(cartId, p2, 3, 2);

		EntityExchangeResult<String> result = this.client.place(6990, validAddress(), this.token);

		assertThat(result.getStatus().value()).isEqualTo(201);
		JsonNode order = json(result);
		UUID orderId = UUID.fromString(order.path("id").asString());
		assertThat(result.getResponseHeaders().getLocation()).hasToString("/api/v1/orders/" + orderId);
		assertThat(order.path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(order.path("productsSubtotal").asLong()).isEqualTo(3000);
		assertThat(order.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(order.path("total").asLong()).isEqualTo(6990);
		assertThat(order.path("totalQuantity").asInt()).isEqualTo(5);
		assertLine(order.path("lines").get(0), p1, "One Piece Vol. 1", 1050, 2, 2100);
		assertLine(order.path("lines").get(1), p2, "Naruto Vol. 1", 300, 3, 900);
		Instant createdAt = Instant.parse(order.path("createdAt").asString());
		assertThat(Instant.parse(order.path("paymentDeadline").asString()))
			.isEqualTo(createdAt.plus(Duration.ofMinutes(30)));
		assertThat(this.orders.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(stock(p1)).isEqualTo(3);
		assertThat(stock(p2)).isEqualTo(2);
		assertThat(this.carts.lines(this.customerId)).isEmpty();
		assertThat(this.orders.movements(p1, "ORDER")).singleElement().satisfies(movement -> {
			assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(-2);
			assertThat(movement.get("order_id")).isEqualTo(orderId);
			assertThat(movement.get("admin_id")).isNull();
		});
		assertThat(this.orders.movements(p2, "ORDER")).singleElement()
			.satisfies(movement -> assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(-3));
	}

	@Test
	@DisplayName("US1 escenario: Crear una orden con el carrito vacío responde 409 cart-empty sin crear carrito ni orden")
	void shouldRejectEmptyCart() {
		EntityExchangeResult<String> result = this.client.place(0, validAddress(), this.token);

		assertConflict(result, "urn:mangateca:problem:cart-empty");
		assertThat(this.orders.countOrders()).isZero();
		assertThat(this.carts.hasCart(this.customerId)).isFalse();
	}

	static Stream<Arguments> unpurchasable() {
		return Stream.of(Arguments.of("despublicado", PublicationStatus.UNPUBLISHED, 5, "UNAVAILABLE"),
				Arguments.of("stock 0", PublicationStatus.PUBLISHED, 0, "OUT_OF_STOCK"),
				Arguments.of("stock 1", PublicationStatus.PUBLISHED, 1, "INSUFFICIENT_STOCK"));
	}

	@ParameterizedTest(name = "P {0} → {3}")
	@MethodSource("unpurchasable")
	@DisplayName("US1 escenario: Crear una orden con líneas no comprables responde 409 sin cambiar carrito ni stock")
	void shouldRejectUnpurchasableLines(String label, PublicationStatus status, int stock, String lineStatus) {
		UUID q = published("Disponible", 1000, 5);
		UUID p = product("Problemático", status, 1000, stock);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, q, 1, 1);
		this.carts.line(cartId, p, 2, 2);

		EntityExchangeResult<String> result = this.client.place(3000, validAddress(), this.token);

		assertConflict(result, "urn:mangateca:problem:cart-not-purchasable");
		JsonNode lines = json(result).path("lines");
		assertThat(lines).hasSize(1);
		assertThat(lines.get(0).path("productId").asString()).isEqualTo(p.toString());
		assertThat(lines.get(0).path("status").asString()).isEqualTo(lineStatus);
		assertThat(lines.get(0).propertyNames()).containsExactlyInAnyOrder("productId", "status");
		assertThat(result.getResponseBody()).doesNotContain("\"quantity\"", "\"stock\"");
		assertThat(this.orders.countOrders()).isZero();
		assertCartLines(q, 1, p, 2);
		assertThat(stock(q)).isEqualTo(5);
		assertThat(stock(p)).isEqualTo(stock);
		assertThat(this.inventory.countMovements(q)).isZero();
		assertThat(this.inventory.countMovements(p)).isZero();
	}

	@Test
	@DisplayName("Edge Cases: varias líneas no comprables a la vez aparecen todas en lines, en el orden del carrito")
	void shouldListEveryUnpurchasableLineInCartOrder() {
		UUID outOfStock = published("Agotado", 1000, 0);
		UUID available = published("Disponible", 1000, 5);
		UUID unpublished = product("Despublicado", PublicationStatus.UNPUBLISHED, 1000, 5);
		UUID insufficient = published("Escaso", 1000, 1);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, outOfStock, 1, 1);
		this.carts.line(cartId, available, 1, 2);
		this.carts.line(cartId, unpublished, 1, 3);
		this.carts.line(cartId, insufficient, 2, 4);

		EntityExchangeResult<String> result = this.client.place(5000, validAddress(), this.token);

		assertConflict(result, "urn:mangateca:problem:cart-not-purchasable");
		JsonNode lines = json(result).path("lines");
		assertThat(lines).hasSize(3);
		assertThat(lines.get(0).path("productId").asString()).isEqualTo(outOfStock.toString());
		assertThat(lines.get(0).path("status").asString()).isEqualTo("OUT_OF_STOCK");
		assertThat(lines.get(1).path("productId").asString()).isEqualTo(unpublished.toString());
		assertThat(lines.get(1).path("status").asString()).isEqualTo("UNAVAILABLE");
		assertThat(lines.get(2).path("productId").asString()).isEqualTo(insufficient.toString());
		assertThat(lines.get(2).path("status").asString()).isEqualTo("INSUFFICIENT_STOCK");
		assertThat(this.orders.countOrders()).isZero();
		assertThat(stock(available)).isEqualTo(5);
	}

	@Test
	@DisplayName("US1 escenario: El total cambió responde 409 order-total-changed sin orden ni cambios")
	void shouldRejectChangedTotal() {
		UUID p = published("Cambia de precio", 1000, 5);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, p, 2, 1);
		this.jdbc.sql("UPDATE products SET price = 1200 WHERE id = :id").param("id", p).update();

		EntityExchangeResult<String> result = this.client.place(5990, validAddress(), this.token);

		assertConflict(result, "urn:mangateca:problem:order-total-changed");
		assertThat(json(result).path("detail").asString()).doesNotContain("5990", "6390");
		assertThat(this.orders.countOrders()).isZero();
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isEqualTo(2));
		assertThat(stock(p)).isEqualTo(5);
		assertThat(this.inventory.countMovements(p)).isZero();
	}

	// --- helpers ---

	private UUID published(String title, long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, title, price, stock);
	}

	private UUID product(String title, PublicationStatus status, long price, int stock) {
		UUID publisherId = this.catalog.publisher("Editorial " + UUID.randomUUID());
		UUID productId = this.catalog.product(title, publisherId).status(status).price(price).insert();
		this.inventory.stock(productId, stock, 0);
		return productId;
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

	private void assertCartLines(UUID first, int firstQuantity, UUID second, int secondQuantity) {
		List<Map<String, Object>> lines = this.carts.lines(this.customerId);
		assertThat(lines).hasSize(2);
		assertThat(lines.get(0).get("product_id")).isEqualTo(first);
		assertThat(lines.get(0).get("quantity")).isEqualTo(firstQuantity);
		assertThat(lines.get(1).get("product_id")).isEqualTo(second);
		assertThat(lines.get(1).get("quantity")).isEqualTo(secondQuantity);
	}

	private static void assertLine(JsonNode line, UUID productId, String title, long unitPrice, int quantity,
			long subtotal) {
		assertThat(line.path("productId").asString()).isEqualTo(productId.toString());
		assertThat(line.path("title").asString()).isEqualTo(title);
		assertThat(line.path("unitPrice").asLong()).isEqualTo(unitPrice);
		assertThat(line.path("quantity").asInt()).isEqualTo(quantity);
		assertThat(line.path("subtotal").asLong()).isEqualTo(subtotal);
	}

	private static void assertConflict(EntityExchangeResult<String> result, String type) {
		assertThat(result.getStatus().value()).isEqualTo(409);
		JsonNode problem = json(result);
		assertThat(problem.path("type").asString()).isEqualTo(type);
		assertThat(result.getResponseBody()).doesNotContain("Ana Pérez", "Av. Siempre Viva");
	}

}

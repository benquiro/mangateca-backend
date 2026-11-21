package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.item;
import static com.mangateca.api.cart.support.CartClient.json;
import static com.mangateca.api.cart.support.CartClient.productIds;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;

/** US2: ver el carrito con precio vigente, subtotales, total y estado (FR-001, FR-008…FR-011; SC-002, SC-006). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartViewIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CartClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.client = new CartClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"));
	}

	@Test
	@DisplayName("US2 escenario: Un cliente sin carrito ve un carrito vacío (sin crear la fila)")
	void shouldShowEmptyCartWithoutCreatingIt() {
		EntityExchangeResult<String> result = this.client.get(this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode cart = json(result);
		assertThat(cart.path("items").isArray()).isTrue();
		assertThat(cart.path("items")).isEmpty();
		assertThat(cart.path("total").asLong()).isZero();
		assertThat(cart.path("totalQuantity").asInt()).isZero();
		assertThat(this.carts.hasCart(this.customerId)).isFalse();
	}

	@Test
	@DisplayName("US2 escenario: Contenido de un carrito (subtotales 2100 y 900, total 3000, 5 unidades)")
	void shouldShowCartContent() {
		UUID p1 = published("One Piece Vol. 1", 1050, 10);
		UUID p2 = published("Berserk Vol. 3", 300, 10);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, p1, 2, 1);
		this.carts.line(cartId, p2, 3, 2);

		JsonNode cart = json(this.client.get(this.token));

		JsonNode line1 = item(cart, p1);
		assertThat(line1.path("title").asString()).isEqualTo("One Piece Vol. 1");
		assertThat(line1.path("coverUrl").asString()).isNotBlank();
		assertThat(line1.path("unitPrice").asLong()).isEqualTo(1050);
		assertThat(line1.path("quantity").asInt()).isEqualTo(2);
		assertThat(line1.path("subtotal").asLong()).isEqualTo(2100);
		assertThat(line1.path("status").asString()).isEqualTo("AVAILABLE");
		assertThat(item(cart, p2).path("subtotal").asLong()).isEqualTo(900);
		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(3000);
		assertThat(cart.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(cart.path("total").asLong()).isEqualTo(6990);
		assertThat(cart.path("totalQuantity").asInt()).isEqualTo(5);
		assertNoStockRevealed(cart);
	}

	@Test
	@DisplayName("US2 escenario: Las líneas aparecen en el orden en que se agregaron")
	void shouldKeepFirstAddOrder() {
		UUID p1 = published("P1", 1000, 10);
		UUID p2 = published("P2", 1000, 10);
		this.client.add(p2, 1, this.token);
		this.client.add(p1, 1, this.token);
		this.client.add(p2, 1, this.token);

		JsonNode cart = json(this.client.get(this.token));

		assertThat(productIds(cart)).containsExactly(p2.toString(), p1.toString());
	}

	@Test
	@DisplayName("US2 escenario: El carrito muestra el precio vigente del producto")
	void shouldShowCurrentPrice() {
		UUID product = published("P", 1000, 10);
		this.client.add(product, 2, this.token);
		this.jdbc.sql("UPDATE products SET price = 1200 WHERE id = :id").param("id", product).update();

		JsonNode line = item(json(this.client.get(this.token)), product);

		assertThat(line.path("unitPrice").asLong()).isEqualTo(1200);
		assertThat(line.path("subtotal").asLong()).isEqualTo(2400);
	}

	static Stream<Arguments> notPurchasable() {
		return Stream.of(Arguments.of("despublicado", "UNAVAILABLE"), Arguments.of("stock 0", "OUT_OF_STOCK"),
				Arguments.of("stock 1", "INSUFFICIENT_STOCK"));
	}

	@ParameterizedTest(name = "{0} → {1}")
	@MethodSource("notPurchasable")
	@DisplayName("US2 outline «Líneas que no se pueden comprar»: estado de la línea, cantidad conservada y total 500")
	void shouldMarkLinesThatCannotBeBought(String change, String status) {
		UUID ok = published("Disponible", 500, 10);
		UUID other = published("Otro", 1000, 10);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, ok, 1, 1);
		this.carts.line(cartId, other, 2, 2);
		switch (change) {
			case "despublicado" -> this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id")
				.param("id", other)
				.update();
			case "stock 0" -> this.inventory.stock(other, 0, 1);
			default -> this.inventory.stock(other, 1, 1);
		}

		JsonNode cart = json(this.client.get(this.token));

		JsonNode line = item(cart, other);
		assertThat(line.path("status").asString()).isEqualTo(status);
		assertThat(line.path("quantity").asInt()).isEqualTo(2);
		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(500);
		assertThat(cart.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(cart.path("total").asLong()).isEqualTo(4490);
		assertThat(cart.path("totalQuantity").asInt()).isEqualTo(1);
		assertNoStockRevealed(cart);
	}

	@Test
	@DisplayName("US2 escenario: Datos de una línea no disponible (sin unitPrice ni subtotal)")
	void shouldOmitPriceOfUnavailableLine() {
		UUID product = published("Retirado", 1000, 10);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 1, 1);
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", product).update();

		JsonNode line = item(json(this.client.get(this.token)), product);

		assertThat(line.path("status").asString()).isEqualTo("UNAVAILABLE");
		assertThat(line.path("title").asString()).isEqualTo("Retirado");
		assertThat(line.path("coverUrl").asString()).isNotBlank();
		assertThat(line.has("unitPrice")).isFalse();
		assertThat(line.has("subtotal")).isFalse();
	}

	@Test
	@DisplayName("US2 escenario: Una línea vuelve a ser comprable al reponer stock")
	void shouldMakeLinePurchasableAgainAfterRestock() {
		UUID product = published("Repuesto", 700, 0);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 2, 1);
		assertThat(item(json(this.client.get(this.token)), product).path("status").asString())
			.isEqualTo("OUT_OF_STOCK");

		this.inventory.stock(product, 5, 1);
		JsonNode cart = json(this.client.get(this.token));

		assertThat(item(cart, product).path("status").asString()).isEqualTo("AVAILABLE");
		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(1400);
		assertThat(cart.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(cart.path("total").asLong()).isEqualTo(5390);
		assertThat(cart.path("totalQuantity").asInt()).isEqualTo(2);
	}

	/** SC-006: las líneas solo exponen los campos del contrato; ninguno es una cantidad de stock. */
	private static void assertNoStockRevealed(JsonNode cart) {
		for (JsonNode line : cart.path("items")) {
			assertThat(line.propertyNames()).isSubsetOf("productId", "title", "coverUrl", "unitPrice", "quantity",
					"subtotal", "status", "authors", "publisher");
		}
		assertThat(cart.propertyNames()).containsExactlyInAnyOrder("items", "productsSubtotal", "shippingCost", "total",
				"missingForFreeShipping", "totalQuantity");
	}

	private UUID published(String title, long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, title, price, stock);
	}

}

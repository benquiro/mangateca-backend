package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.item;
import static com.mangateca.api.cart.support.CartClient.json;
import static com.mangateca.api.cart.support.CartClient.productIds;
import static org.assertj.core.api.Assertions.assertThat;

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

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;

/** US3: fijar cantidad, quitar líneas y vaciar el carrito (FR-011…FR-015). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartModifyIT {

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
	@DisplayName("US3 escenario: Fijar la cantidad de una línea (2 → 4 con stock 5)")
	void shouldSetLineQuantity() {
		UUID product = published("P", 1000, 5);
		this.client.add(product, 2, this.token);

		EntityExchangeResult<String> result = this.client.setQuantity(product, 4, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(item(json(result), product).path("quantity").asInt()).isEqualTo(4);
		assertThat(storedQuantity(product)).isEqualTo(4);
	}

	@Test
	@DisplayName("US3 escenario: Fijar una cantidad mayor que el stock disponible → 409 cart-insufficient-stock")
	void shouldRejectQuantityAboveStock() {
		UUID product = published("P", 1000, 3);
		this.client.add(product, 2, this.token);

		EntityExchangeResult<String> result = this.client.setQuantity(product, 5, this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:cart-insufficient-stock");
		assertThat(storedQuantity(product)).isEqualTo(2);
	}

	@Test
	@DisplayName("US3 escenario: Reducir la cantidad de una línea con stock insuficiente (4 con stock 2 → 2, AVAILABLE)")
	void shouldAllowReducingLineWithInsufficientStock() {
		UUID product = published("P", 1000, 2);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 4, 1);

		EntityExchangeResult<String> result = this.client.setQuantity(product, 2, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode line = item(json(result), product);
		assertThat(line.path("quantity").asInt()).isEqualTo(2);
		assertThat(line.path("status").asString()).isEqualTo("AVAILABLE");
	}

	@Test
	@DisplayName("US3 escenario: Aumentar la cantidad de una línea agotada → 409 product-out-of-stock")
	void shouldRejectIncreasingOutOfStockLine() {
		UUID product = published("P", 1000, 0);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 1, 1);

		EntityExchangeResult<String> result = this.client.setQuantity(product, 2, this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:product-out-of-stock");
		assertThat(storedQuantity(product)).isEqualTo(1);
	}

	@Test
	@DisplayName("US3 escenario: Fijar la cantidad de un producto que no está en el carrito → 404")
	void shouldReturn404WhenSettingMissingLine() {
		UUID inCart = published("P", 1000, 5);
		UUID other = published("Q", 1000, 5);
		this.client.add(inCart, 1, this.token);

		EntityExchangeResult<String> result = this.client.setQuantity(other, 1, this.token);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(this.carts.lines(this.customerId)).hasSize(1);
	}

	@Test
	@DisplayName("US3 escenario: Quitar una línea")
	void shouldRemoveLine() {
		UUID p = published("P", 1000, 5);
		UUID q = published("Q", 1000, 5);
		this.client.add(p, 1, this.token);
		this.client.add(q, 1, this.token);

		EntityExchangeResult<String> result = this.client.remove(p, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(productIds(json(result))).containsExactly(q.toString());
		assertThat(this.carts.lines(this.customerId)).hasSize(1);
	}

	@Test
	@DisplayName("US3 escenario: Quitar una línea no comprable (producto despublicado)")
	void shouldRemoveUnavailableLine() {
		UUID p = published("P", 1000, 5);
		this.client.add(p, 1, this.token);
		unpublish(p);

		EntityExchangeResult<String> result = this.client.remove(p, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(json(result).path("items")).isEmpty();
		assertThat(this.carts.lines(this.customerId)).isEmpty();
	}

	@Test
	@DisplayName("US3 escenario: Quitar un producto que no está en el carrito → 404")
	void shouldReturn404WhenRemovingMissingLine() {
		UUID p = published("P", 1000, 5);
		this.client.add(p, 1, this.token);

		EntityExchangeResult<String> result = this.client.remove(UUID.randomUUID(), this.token);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(this.carts.lines(this.customerId)).hasSize(1);
	}

	@Test
	@DisplayName("US3 escenario: Vaciar el carrito (la fila de carts persiste)")
	void shouldClearCart() {
		UUID p = published("P", 1000, 5);
		UUID q = published("Q", 1000, 5);
		this.client.add(p, 1, this.token);
		this.client.add(q, 2, this.token);

		EntityExchangeResult<String> result = this.client.clear(this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode cart = json(result);
		assertThat(cart.path("items")).isEmpty();
		assertThat(cart.path("total").asLong()).isZero();
		assertThat(this.carts.lines(this.customerId)).isEmpty();
		assertThat(this.carts.hasCart(this.customerId)).isTrue();
	}

	@Test
	@DisplayName("US3 escenario: Vaciar un carrito vacío → 200 vacío, también sin fila (no la crea)")
	void shouldClearEmptyCart() {
		EntityExchangeResult<String> withoutRow = this.client.clear(this.token);
		this.carts.cart(this.customerId);
		EntityExchangeResult<String> withRow = this.client.clear(this.token);

		assertThat(withoutRow.getStatus().value()).isEqualTo(200);
		assertThat(json(withoutRow).path("items")).isEmpty();
		assertThat(withRow.getStatus().value()).isEqualTo(200);
		assertThat(json(withRow).path("items")).isEmpty();
	}

	@Test
	@DisplayName("US3 / Edge Cases: Vaciar sin carrito no crea la fila")
	void shouldNotCreateCartWhenClearing() {
		this.client.clear(this.token);

		assertThat(this.carts.hasCart(this.customerId)).isFalse();
	}

	@Test
	@DisplayName("Edge Cases: fijar la cantidad de una línea UNAVAILABLE → 404 y la línea no cambia")
	void shouldReturn404WhenSettingUnavailableLine() {
		UUID p = published("P", 1000, 5);
		this.client.add(p, 1, this.token);
		unpublish(p);

		EntityExchangeResult<String> result = this.client.setQuantity(p, 2, this.token);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(storedQuantity(p)).isEqualTo(1);
	}

	private int storedQuantity(UUID productId) {
		return this.carts.lines(this.customerId)
			.stream()
			.filter(line -> productId.equals(line.get("product_id")))
			.map(line -> ((Number) line.get("quantity")).intValue())
			.findFirst()
			.orElseThrow();
	}

	private void unpublish(UUID productId) {
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", productId).update();
	}

	private UUID published(String title, long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, title, price, stock);
	}

}

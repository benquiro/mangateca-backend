package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.errorFields;
import static com.mangateca.api.cart.support.CartClient.json;
import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;

/** US1: agregar productos al carrito (FR-001, FR-004…FR-007, FR-017, FR-018; SC-005). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartAddIT {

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
	@DisplayName("US1 escenario: Agregar un producto disponible a un carrito vacío (stock y movimientos sin cambios)")
	void shouldAddAvailableProductToEmptyCart() {
		UUID product = published("One Piece Vol. 1", 1050, 5);

		EntityExchangeResult<String> result = this.client.add(product, 2, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode cart = json(result);
		assertThat(cart.path("items")).hasSize(1);
		JsonNode item = cart.path("items").get(0);
		assertThat(item.path("productId").asString()).isEqualTo(product.toString());
		assertThat(item.path("quantity").asInt()).isEqualTo(2);
		assertThat(item.path("status").asString()).isEqualTo("AVAILABLE");
		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(2100);
		assertThat(cart.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(cart.path("total").asLong()).isEqualTo(6090);
		assertThat(cart.path("totalQuantity").asInt()).isEqualTo(2);
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isEqualTo(2));
		Map<String, Object> stock = this.inventory.findStock(product).orElseThrow();
		assertThat(stock.get("quantity")).isEqualTo(5);
		assertThat(((Number) stock.get("version")).longValue()).isZero();
		assertThat(this.inventory.countMovements(product)).isZero();
	}

	@Test
	@DisplayName("US1 escenario: Agregar un producto que ya está en el carrito suma la cantidad")
	void shouldSumQuantityForProductAlreadyInCart() {
		UUID product = published("One Piece Vol. 1", 1050, 5);
		this.client.add(product, 2, this.token);

		EntityExchangeResult<String> result = this.client.add(product, 1, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode cart = json(result);
		assertThat(cart.path("items")).hasSize(1);
		assertThat(cart.path("items").get(0).path("quantity").asInt()).isEqualTo(3);
		assertThat(this.carts.lines(this.customerId)).hasSize(1);
	}

	@Test
	@DisplayName("US1 escenario: Agregar un producto agotado responde 409 product-out-of-stock y no cambia el carrito")
	void shouldRejectOutOfStockProduct() {
		UUID product = published("Agotado", 1000, 0);

		EntityExchangeResult<String> result = this.client.add(product, 1, this.token);

		assertConflict(result, "urn:mangateca:problem:product-out-of-stock");
		assertThat(this.carts.hasCart(this.customerId)).isFalse();
	}

	@Test
	@DisplayName("US1 escenario: Agregar más unidades de las disponibles responde 409 cart-insufficient-stock")
	void shouldRejectMoreUnitsThanAvailable() {
		UUID product = published("Escaso", 1000, 3);
		this.client.add(product, 2, this.token);

		EntityExchangeResult<String> result = this.client.add(product, 2, this.token);

		assertConflict(result, "urn:mangateca:problem:cart-insufficient-stock");
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isEqualTo(2));
	}

	static Stream<Arguments> unsellable() {
		return Stream.of(Arguments.of("DRAFT"), Arguments.of("UNPUBLISHED"), Arguments.of("inexistente"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("unsellable")
	@DisplayName("US1 outline «no se puede vender»: 404 con el mismo cuerpo que el catálogo y sin crear el carrito")
	void shouldReturnCatalogNotFoundForUnsellableProduct(String kind) {
		UUID product = switch (kind) {
			case "DRAFT" -> unpublished(PublicationStatus.DRAFT);
			case "UNPUBLISHED" -> unpublished(PublicationStatus.UNPUBLISHED);
			default -> UUID.randomUUID();
		};

		EntityExchangeResult<String> result = this.client.add(product, 1, this.token);
		EntityExchangeResult<String> catalogResult = this.client.exchange(HttpMethod.GET,
				"/api/v1/products/" + UUID.randomUUID(), null, null);

		assertThat(result.getStatus().value()).isEqualTo(404);
		JsonNode problem = json(result);
		JsonNode catalogProblem = json(catalogResult);
		for (String field : List.of("type", "title", "status", "detail")) {
			assertThat(problem.path(field)).as(field).isEqualTo(catalogProblem.path(field));
		}
		assertThat(this.carts.hasCart(this.customerId)).isFalse();
	}

	@Test
	@DisplayName("Edge Cases 8 + 3: la línea quedaría en 11 aunque haya stock → 400 errors[quantity], sigue en 8")
	void shouldRejectResultingQuantityAboveTen() {
		UUID product = published("Popular", 1000, 20);
		this.client.add(product, 8, this.token);

		EntityExchangeResult<String> result = this.client.add(product, 3, this.token);

		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(errorFields(json(result))).contains("quantity");
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isEqualTo(8));
	}

	@Test
	@DisplayName("Edge Cases carrito lleno: con 50 líneas un producto nuevo → 409 cart-full; una línea existente → 200")
	void shouldRejectNewLineWhenCartIsFull() {
		UUID cartId = this.carts.cart(this.customerId);
		UUID first = null;
		for (int i = 1; i <= 50; i++) {
			UUID product = published("Tomo " + i, 1000, 5);
			this.carts.line(cartId, product, 1, i);
			if (first == null) {
				first = product;
			}
		}
		UUID extra = published("Tomo 51", 1000, 5);

		EntityExchangeResult<String> full = this.client.add(extra, 1, this.token);
		EntityExchangeResult<String> existing = this.client.add(first, 1, this.token);

		assertConflict(full, "urn:mangateca:problem:cart-full");
		assertThat(existing.getStatus().value()).isEqualTo(200);
		assertThat(json(existing).path("items")).hasSize(50);
		assertThat(this.carts.lines(this.customerId)).hasSize(50);
	}

	private void assertConflict(EntityExchangeResult<String> result, String type) {
		assertThat(result.getStatus().value()).isEqualTo(409);
		JsonNode problem = json(result);
		assertThat(problem.path("type").asString()).isEqualTo(type);
		assertThat(problem.path("detail").asString()).as("SC-005: el detail no revela el stock").doesNotContainPattern("\\d");
	}

	private UUID published(String title, long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, title, price, stock);
	}

	private UUID unpublished(PublicationStatus status) {
		UUID publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		UUID product = this.catalog.product("No vendible", publisher).status(status).price(1000).insert();
		this.inventory.stock(product, 5, 0);
		return product;
	}

}

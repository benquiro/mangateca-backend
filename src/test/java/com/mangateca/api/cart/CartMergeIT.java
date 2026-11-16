package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.item;
import static com.mangateca.api.cart.support.CartClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.domain.GuestCartToken;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.cart.support.GuestCartClient;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import tools.jackson.databind.JsonNode;

/** US7 / FR-018, SC-005: fusión idempotente del carrito de invitado en el del cliente. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartMergeIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private GuestCartClient guests;

	private CartTestData carts;

	private UUID productA;

	private UUID productB;

	private UUID customerId;

	private String bearer;

	@BeforeEach
	void setUp() {
		this.guests = new GuestCartClient(this.restClient);
		this.carts = new CartTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		this.carts.clear();
		catalog.clear();
		this.productA = CartTestData.publishedProduct(catalog, inventory, "Manga A", 5000, 20);
		this.productB = CartTestData.publishedProduct(catalog, inventory, "Manga B", 3000, 20);
		this.customerId = UUID.randomUUID();
		this.bearer = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"));
	}

	private String guestWith(UUID product, int quantity) {
		return json(this.guests.create(product, quantity)).path("guestCartToken").asString();
	}

	@Test
	@DisplayName("escenario 2: A ×2 del cliente + A ×1 y B ×1 del invitado ⇒ A ×3, B ×1 y el invitado deja de existir")
	void mergesAndDeletesTheGuestCart() {
		UUID customerCart = this.carts.cart(this.customerId);
		this.carts.line(customerCart, this.productA, 2, 1);
		String token = guestWith(this.productA, 1);
		this.guests.add(token, this.productB, 1);

		EntityExchangeResult<String> merged = this.guests.merge(token, this.bearer);

		assertThat(merged.getStatus().value()).isEqualTo(200);
		JsonNode body = json(merged);
		assertThat(item(body.path("cart"), this.productA).path("quantity").asInt()).isEqualTo(3);
		assertThat(item(body.path("cart"), this.productB).path("quantity").asInt()).isEqualTo(1);
		assertThat(body.path("adjustedLines")).isEmpty();
		assertThat(this.carts.hasGuestCart(GuestCartToken.hash(token))).isFalse();
		assertThat(this.carts.lines(this.customerId)).extracting(row -> row.get("quantity")).containsExactly(3, 1);
	}

	@Test
	@DisplayName("repetir la fusión responde 404 y no toca el carrito del cliente")
	void repeatedMergeIsNotFoundAndLeavesTheCustomerCartUntouched() {
		String token = guestWith(this.productA, 2);
		this.guests.merge(token, this.bearer);

		EntityExchangeResult<String> again = this.guests.merge(token, this.bearer);

		assertThat(again.getStatus().value()).isEqualTo(404);
		assertThat(this.carts.lines(this.customerId)).extracting(row -> row.get("quantity")).containsExactly(2);
	}

	@Test
	@DisplayName("cliente sin carrito: se crea con las líneas del invitado; con credencial inventada no se crea nada")
	void createsTheCustomerCartOnlyWhenTheMergeSucceeds() {
		assertThat(this.guests.merge(GuestCartToken.generate().value(), this.bearer).getStatus().value())
			.isEqualTo(404);
		assertThat(this.carts.hasCart(this.customerId)).isFalse();

		String token = guestWith(this.productB, 3);
		EntityExchangeResult<String> merged = this.guests.merge(token, this.bearer);

		assertThat(merged.getStatus().value()).isEqualTo(200);
		assertThat(this.carts.hasCart(this.customerId)).isTrue();
		assertThat(this.carts.lines(this.customerId)).extracting(row -> row.get("quantity")).containsExactly(3);
	}

	@Test
	@DisplayName("recorta a 10 por línea y al stock vigente e informa adjustedLines con el motivo")
	void clampsAndReportsAdjustedLines() {
		UUID customerCart = this.carts.cart(this.customerId);
		this.carts.line(customerCart, this.productA, 8, 1);
		String token = guestWith(this.productA, 4);
		this.guests.add(token, this.productB, 5);
		new InventoryTestData(this.jdbc).stock(this.productB, 2, 1);

		JsonNode body = json(this.guests.merge(token, this.bearer));

		assertThat(item(body.path("cart"), this.productA).path("quantity").asInt()).isEqualTo(10);
		assertThat(item(body.path("cart"), this.productB).path("quantity").asInt()).isEqualTo(2);
		JsonNode adjusted = body.path("adjustedLines");
		assertThat(adjusted).hasSize(2);
		assertThat(adjusted.get(0).path("reason").asString()).isEqualTo("LINE_MAXIMUM");
		assertThat(adjusted.get(0).path("requestedQuantity").asInt()).isEqualTo(12);
		assertThat(adjusted.get(0).path("resultingQuantity").asInt()).isEqualTo(10);
		assertThat(adjusted.get(1).path("reason").asString()).isEqualTo("STOCK");
		assertThat(adjusted.get(1).path("resultingQuantity").asInt()).isEqualTo(2);
	}

	@Test
	@DisplayName("dos fusiones concurrentes de la misma credencial suman una sola vez")
	void concurrentMergesOfTheSameCredentialSumOnce() throws Exception {
		UUID customerCart = this.carts.cart(this.customerId);
		this.carts.line(customerCart, this.productA, 1, 1);
		String token = guestWith(this.productA, 2);

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> merge = () -> this.guests.merge(token, this.bearer).getStatus().value();
			Future<Integer> first = executor.submit(merge);
			Future<Integer> second = executor.submit(merge);

			assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 404);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(this.carts.lines(this.customerId)).extracting(row -> row.get("quantity")).containsExactly(3);
	}

}

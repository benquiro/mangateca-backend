package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.item;
import static com.mangateca.api.cart.support.CartClient.json;
import static com.mangateca.api.cart.support.CartClient.productIds;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.domain.GuestCartToken;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.cart.support.GuestCartClient;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import tools.jackson.databind.JsonNode;

/** US7 / FR-017, FR-019, FR-028: carrito de invitado con credencial opaca (research R12). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class GuestCartIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private com.mangateca.api.TestSecurityConfiguration.TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	private GuestCartClient guests;

	private CartTestData carts;

	private UUID product;

	private UUID other;

	private Instant start;

	@BeforeEach
	void setUp() {
		// El MutableClock trunca a milisegundos: el instante inicial también, para comparar sin pérdida.
		this.start = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		this.clock.set(this.start);
		this.guests = new GuestCartClient(this.restClient);
		this.carts = new CartTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		this.carts.clear();
		catalog.clear();
		this.product = CartTestData.publishedProduct(catalog, inventory, "Manga invitado", 5000, 3);
		this.other = CartTestData.publishedProduct(catalog, inventory, "Otro manga", 3000, 20);
	}

	private String createWithProduct(UUID productId, int quantity) {
		EntityExchangeResult<String> created = this.guests.create(productId, quantity);
		assertThat(created.getStatus().value()).isEqualTo(201);
		return json(created).path("guestCartToken").asString();
	}

	/** Cuerpo del problema sin el {@code requestId}, que es distinto en cada petición. */
	private static String withoutRequestId(EntityExchangeResult<String> response) {
		return java.util.Objects.requireNonNull(response.getResponseBody()).replaceAll("\"requestId\":\"[^\"]*\"", "");
	}

	private Instant lastActivity(String token) {
		return this.jdbc.sql("SELECT last_activity_at FROM carts WHERE guest_token_hash = :hash")
			.param("hash", GuestCartToken.hash(token))
			.query(Timestamp.class)
			.single()
			.toInstant();
	}

	@Test
	@DisplayName("escenario 1: crear con la primera línea devuelve la credencial una vez y la base solo guarda su SHA-256")
	void createsWithFirstLineAndStoresOnlyTheHash() {
		EntityExchangeResult<String> created = this.guests.create(this.product, 2);

		assertThat(created.getStatus().value()).isEqualTo(201);
		JsonNode body = json(created);
		String token = body.path("guestCartToken").asString();
		assertThat(token).hasSize(GuestCartToken.LENGTH).matches("[A-Za-z0-9_-]{43}");
		assertThat(item(body.path("cart"), this.product).path("quantity").asInt()).isEqualTo(2);
		assertThat(this.carts.hasGuestCart(GuestCartToken.hash(token))).isTrue();
		assertThat(this.jdbc.sql("SELECT count(*) FROM carts WHERE guest_token_hash = :token")
			.param("token", token)
			.query(Long.class)
			.single()).isZero();
		assertThat(this.jdbc.sql("SELECT count(*) FROM carts WHERE customer_id IS NULL").query(Long.class).single())
			.isEqualTo(1);
		assertThat(this.guests.get(token).getResponseBody()).doesNotContain(token);
	}

	@Test
	@DisplayName("escenario 1: dos creaciones devuelven credenciales distintas y la primera línea es opcional")
	void twoCreationsReturnDifferentTokens() {
		String first = json(this.guests.create(null, 0)).path("guestCartToken").asString();
		EntityExchangeResult<String> second = this.guests.create(null, 0);

		assertThat(second.getStatus().value()).isEqualTo(201);
		assertThat(json(second).path("guestCartToken").asString()).isNotEqualTo(first);
		assertThat(json(second).path("cart").path("items")).isEmpty();
		assertThat(this.carts.countGuestCarts()).isEqualTo(2);
	}

	@Test
	@DisplayName("una primera línea rechazada (404, 409, 400) no crea el carrito")
	void rejectedFirstLineDoesNotCreateTheCart() {
		assertThat(this.guests.create(UUID.randomUUID(), 1).getStatus().value()).isEqualTo(404);
		assertThat(this.guests.create(this.product, 4).getStatus().value()).isEqualTo(409);
		assertThat(this.guests.create(this.product, 11).getStatus().value()).isEqualTo(400);

		assertThat(this.carts.countGuestCarts()).isZero();
	}

	@Test
	@DisplayName("escenario 1: consultar, añadir, cambiar, quitar y vaciar con las mismas reglas que /carts/me")
	void readsAndWritesWithTheCustomerCartRules() {
		String token = createWithProduct(this.product, 1);

		EntityExchangeResult<String> added = this.guests.add(token, this.other, 4);
		assertThat(added.getStatus().value()).isEqualTo(200);
		assertThat(productIds(json(added))).containsExactly(this.product.toString(), this.other.toString());
		assertThat(this.guests.add(token, this.other, 7).getStatus().value()).isEqualTo(400);
		assertThat(this.guests.add(token, this.product, 3).getStatus().value()).isEqualTo(409);

		EntityExchangeResult<String> changed = this.guests.setQuantity(token, this.other, 2);
		assertThat(item(json(changed), this.other).path("quantity").asInt()).isEqualTo(2);
		assertThat(this.guests.setQuantity(token, UUID.randomUUID(), 1).getStatus().value()).isEqualTo(404);

		EntityExchangeResult<String> removed = this.guests.remove(token, this.product);
		assertThat(productIds(json(removed))).containsExactly(this.other.toString());
		assertThat(this.guests.remove(token, this.product).getStatus().value()).isEqualTo(404);

		assertThat(this.guests.clear(token).getStatus().value()).isEqualTo(204);
		assertThat(json(this.guests.get(token)).path("items")).isEmpty();
		assertThat(this.carts.hasGuestCart(GuestCartToken.hash(token))).isTrue();
	}

	@Test
	@DisplayName("FR-019: las escrituras renuevan last_activity_at y las lecturas no")
	void writesRenewTheActivityAndReadsDoNot() {
		String token = createWithProduct(this.product, 1);
		assertThat(lastActivity(token)).isEqualTo(this.start);

		this.clock.set(this.start.plus(Duration.ofDays(2)));
		assertThat(this.guests.get(token).getStatus().value()).isEqualTo(200);
		assertThat(lastActivity(token)).isEqualTo(this.start);

		this.guests.add(token, this.other, 1);
		assertThat(lastActivity(token)).isEqualTo(this.start.plus(Duration.ofDays(2)));

		this.clock.set(this.start.plus(Duration.ofDays(3)));
		this.guests.setQuantity(token, this.other, 2);
		assertThat(lastActivity(token)).isEqualTo(this.start.plus(Duration.ofDays(3)));

		this.clock.set(this.start.plus(Duration.ofDays(4)));
		this.guests.remove(token, this.other);
		assertThat(lastActivity(token)).isEqualTo(this.start.plus(Duration.ofDays(4)));

		this.clock.set(this.start.plus(Duration.ofDays(5)));
		this.guests.clear(token);
		assertThat(lastActivity(token)).isEqualTo(this.start.plus(Duration.ofDays(5)));
	}

	@Test
	@DisplayName("escenario 3 / FR-028: credencial inventada, caducada (≥ 30 días) y ya fusionada responden el mismo 404")
	void invalidExpiredAndMergedCredentialsAnswerTheSame404() {
		String invented = GuestCartToken.generate().value();
		String expired = GuestCartToken.generate().value();
		this.carts.guestCart(GuestCartToken.hash(expired), this.start.minus(Duration.ofDays(30)));
		String alive = GuestCartToken.generate().value();
		this.carts.guestCart(GuestCartToken.hash(alive), this.start.minus(Duration.ofDays(29)));

		EntityExchangeResult<String> inventedResponse = this.guests.get(invented);
		EntityExchangeResult<String> expiredResponse = this.guests.get(expired);

		assertThat(inventedResponse.getStatus().value()).isEqualTo(404);
		assertThat(expiredResponse.getStatus().value()).isEqualTo(404);
		assertThat(withoutRequestId(expiredResponse)).isEqualTo(withoutRequestId(inventedResponse));
		assertThat(json(inventedResponse).path("type").asString()).isEqualTo("about:blank");
		assertThat(this.guests.add(expired, this.product, 1).getStatus().value()).isEqualTo(404);
		assertThat(this.guests.clear(expired).getStatus().value()).isEqualTo(404);
		assertThat(this.guests.get(alive).getStatus().value()).isEqualTo(200);

		// Ya fusionada: la fusión borra el carrito, y su credencial responde el mismo 404 que una inventada.
		String merged = createWithProduct(this.product, 1);
		String bearer = this.tokens.token(UUID.randomUUID().toString(), java.util.List.of("CUSTOMER"));
		assertThat(this.guests.merge(merged, bearer).getStatus().value()).isEqualTo(200);
		EntityExchangeResult<String> mergedResponse = this.guests.get(merged);
		assertThat(mergedResponse.getStatus().value()).isEqualTo(404);
		assertThat(withoutRequestId(mergedResponse)).isEqualTo(withoutRequestId(inventedResponse));
		assertThat(this.carts.hasGuestCart(GuestCartToken.hash(expired))).isTrue();
	}

	@Test
	@DisplayName("escenario 4 / FR-017: un carrito de invitado no tiene ruta de pago: /orders sin JWT es 401")
	void ordersStillRequireAJwt() {
		String token = createWithProduct(this.product, 1);

		EntityExchangeResult<String> response = this.guests.exchange(org.springframework.http.HttpMethod.POST,
				"/api/v1/orders", "{}", token, null);

		assertThat(response.getStatus().value()).isEqualTo(401);
	}

}

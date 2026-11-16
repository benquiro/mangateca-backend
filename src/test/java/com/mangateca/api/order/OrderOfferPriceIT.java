package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US5 / FR-014a: carrito y pedido usan el precio efectivo; el pedido ya creado no cambia con la oferta. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderOfferPriceIT {

	private static final String EMAIL = "cliente@example.com";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	private OrderClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	private Instant now;

	@BeforeEach
	void setUp() {
		this.now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
		this.clock.set(this.now);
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
	@DisplayName("US5 escenario 5: el carrito y la línea del pedido llevan el precio de venta de la oferta vigente")
	void shouldUseSalePriceInCartAndOrderLine() {
		UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "En oferta", 1000, 5);
		offer(product, 700, 1000, this.now.minusSeconds(60), this.now.plus(Duration.ofHours(2)));
		this.carts.line(this.carts.cart(this.customerId), product, 2, 1);

		JsonNode cart = cart();
		assertThat(cart.path("items").get(0).path("unitPrice").asLong()).isEqualTo(700);
		assertThat(cart.path("productsSubtotal").asLong()).isEqualTo(1400);

		EntityExchangeResult<String> placed = this.client.place(1400 + 3990, validAddress(), this.token);

		assertThat(placed.getStatus().value()).isEqualTo(201);
		JsonNode line = json(placed).path("lines").get(0);
		assertThat(line.path("unitPrice").asLong()).isEqualTo(700);
		assertThat(line.path("subtotal").asLong()).isEqualTo(1400);
		assertThat(json(placed).path("productsSubtotal").asLong()).isEqualTo(1400);
	}

	@Test
	@DisplayName("US5 escenario 6: si la oferta termina antes de crear el pedido, rige el precio normal (409 order-total-changed)")
	void shouldUseNormalPriceWhenOfferEndsBeforeOrderCreation() {
		UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "Termina", 1000, 5);
		Instant ends = this.now.plus(Duration.ofMinutes(10));
		offer(product, 700, 1000, this.now.minusSeconds(60), ends);
		this.carts.line(this.carts.cart(this.customerId), product, 2, 1);
		assertThat(cart().path("items").get(0).path("unitPrice").asLong()).isEqualTo(700);

		this.clock.set(ends);

		EntityExchangeResult<String> stale = this.client.place(1400 + 3990, validAddress(), this.token);
		assertThat(stale.getStatus().value()).isEqualTo(409);
		assertThat(json(stale).path("type").asString()).isEqualTo("urn:mangateca:problem:order-total-changed");
		assertThat(this.orders.countOrders()).isZero();
		assertThat(cart().path("items").get(0).path("unitPrice").asLong()).isEqualTo(1000);

		EntityExchangeResult<String> placed = this.client.place(2000 + 3990, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		assertThat(json(placed).path("lines").get(0).path("unitPrice").asLong()).isEqualTo(1000);
	}

	@Test
	@DisplayName("US5 / FR-014a: un pedido creado no cambia si la oferta empieza o termina después")
	void shouldNotChangeAnExistingOrderWhenTheOfferChangesLater() {
		UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "Estable", 1000, 5);
		Instant ends = this.now.plus(Duration.ofMinutes(10));
		offer(product, 700, 1000, this.now.minusSeconds(60), ends);
		this.carts.line(this.carts.cart(this.customerId), product, 1, 1);
		EntityExchangeResult<String> placed = this.client.place(700 + 3990, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());

		this.clock.set(ends.plusSeconds(1));
		offer(product, 500, 1000, ends.plusSeconds(60), ends.plus(Duration.ofHours(1)));
		this.clock.set(ends.plusSeconds(120));

		JsonNode order = json(this.client.get(orderId, this.token));
		assertThat(order.path("lines").get(0).path("unitPrice").asLong()).isEqualTo(700);
		assertThat(order.path("total").asLong()).isEqualTo(700 + 3990);
	}

	private JsonNode cart() {
		EntityExchangeResult<String> result = this.restClient.get()
			.uri("/api/v1/carts/me")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token)
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

	private void offer(UUID product, long sale, long previous, Instant starts, Instant ends) {
		this.jdbc.sql("""
				INSERT INTO product_offers (id, product_id, sale_price, previous_price, starts_at, ends_at, created_at,
				  updated_at) VALUES (:id, :product, :sale, :previous, :starts, :ends, now(), now())""")
			.param("id", UUID.randomUUID())
			.param("product", product)
			.param("sale", sale)
			.param("previous", previous)
			.param("starts", java.sql.Timestamp.from(starts))
			.param("ends", java.sql.Timestamp.from(ends))
			.update();
	}

}

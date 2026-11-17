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

/** US3: historial de órdenes del cliente (FR-003, FR-018, FR-019; SC-001). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderHistoryIT {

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
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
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
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
	}

	@Test
	@DisplayName("US3 escenario: Listar mis órdenes → de la más reciente a la más antigua, paginadas, sin las de otros clientes")
	void shouldListOwnOrdersNewestFirst() {
		UUID product = published(1000, 10);
		UUID a = seeded(this.customerId, OrderStatus.PAID, product, 1);
		UUID b = seeded(this.customerId, OrderStatus.PENDING_PAYMENT, product, 2);
		UUID c = seeded(this.customerId, OrderStatus.CANCELLED, product, 3);
		seeded(UUID.randomUUID(), OrderStatus.PAID, product, 1);

		EntityExchangeResult<String> result = this.client.list("size=2", this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode page = json(result);
		JsonNode content = page.path("content");
		assertThat(content).hasSize(2);
		assertThat(content.get(0).path("id").asString()).isEqualTo(c.toString());
		assertThat(content.get(1).path("id").asString()).isEqualTo(b.toString());
		JsonNode newest = content.get(0);
		assertThat(newest.has("createdAt")).isTrue();
		assertThat(newest.path("status").asString()).isEqualTo("CANCELLED");
		assertThat(newest.path("total").asLong()).isEqualTo(3000);
		assertThat(newest.path("totalQuantity").asInt()).isEqualTo(3);
		assertThat(page.path("page").path("totalElements").asLong()).isEqualTo(3);
		assertThat(page.path("page").path("totalPages").asInt()).isEqualTo(2);

		JsonNode second = json(this.client.list("size=2&page=1", this.token)).path("content");
		assertThat(second).singleElement()
			.satisfies(order -> assertThat(order.path("id").asString()).isEqualTo(a.toString()));
	}

	@Test
	@DisplayName("US3 escenario: Un cliente sin órdenes → content vacío y totalElements 0")
	void shouldReturnEmptyPageForCustomerWithoutOrders() {
		seeded(UUID.randomUUID(), OrderStatus.PAID, published(1000, 5), 1);

		EntityExchangeResult<String> result = this.client.list("", this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode page = json(result);
		assertThat(page.path("content")).isEmpty();
		assertThat(page.path("page").path("totalElements").asLong()).isZero();
	}

	@Test
	@DisplayName("US3 escenario: Detalle de una orden pagada → líneas, dirección, historial e intentos sin el token")
	void shouldShowOrderDetail() {
		UUID product = published(1000, 5);
		UUID orderId = placed(product, 2, 5990);
		this.mutableClock.advance(Duration.ofMinutes(1));
		this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.token);

		EntityExchangeResult<String> result = this.client.get(orderId, this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.path("id").asString()).isEqualTo(orderId.toString());
		assertThat(order.path("status").asString()).isEqualTo("PAID");
		assertThat(order.path("productsSubtotal").asLong()).isEqualTo(2000);
		assertThat(order.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(order.path("total").asLong()).isEqualTo(5990);
		assertThat(order.has("paymentDeadline")).isTrue();
		assertThat(order.path("shippingAddress").path("recipient").asString()).isEqualTo("Ana Pérez");
		assertThat(order.path("shippingAddress").path("commune").asString()).isEqualTo("Providencia");
		JsonNode line = order.path("lines").get(0);
		assertThat(line.path("productId").asString()).isEqualTo(product.toString());
		assertThat(line.has("title")).isTrue();
		assertThat(line.path("unitPrice").asLong()).isEqualTo(1000);
		assertThat(line.path("quantity").asInt()).isEqualTo(2);
		assertThat(line.path("subtotal").asLong()).isEqualTo(2000);
		assertThat(line.path("coverUrl").asString()).as("punto 19: portada actual del producto")
			.isEqualTo("https://covers.example/cover.jpg");
		JsonNode history = order.path("statusHistory");
		assertThat(history).hasSize(2);
		assertThat(history.get(0).path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(history.get(1).path("status").asString()).isEqualTo("PAID");
		assertThat(history.get(1).has("changedAt")).isTrue();
		JsonNode attempt = order.path("paymentAttempts").get(0);
		assertThat(order.path("paymentAttempts")).hasSize(1);
		assertThat(attempt.path("result").asString()).isEqualTo("APPROVED");
		assertThat(attempt.path("amount").asLong()).isEqualTo(5990);
		assertThat(attempt.path("gatewayReference").asString()).startsWith("sim_");
		assertThat(attempt.has("attemptedAt")).isTrue();
		assertThat(attempt.has("paymentToken")).isFalse();
		assertThat(result.getResponseBody()).doesNotContain("tok_visa");
	}

	@Test
	@DisplayName("US3 escenario: Filtrar mis órdenes por estado → status=PAID devuelve solo la pagada")
	void shouldFilterByStatus() {
		UUID product = published(1000, 5);
		UUID paid = seeded(this.customerId, OrderStatus.PAID, product, 1);
		seeded(this.customerId, OrderStatus.CANCELLED, product, 1);

		JsonNode content = json(this.client.list("status=PAID", this.token)).path("content");

		assertThat(content).singleElement().satisfies(order -> {
			assertThat(order.path("id").asString()).isEqualTo(paid.toString());
			assertThat(order.path("status").asString()).isEqualTo("PAID");
		});
	}

	@Test
	@DisplayName("US1 escenario: Los precios de la orden no cambian después de crearla")
	void shouldKeepFrozenPricesAfterPriceChange() {
		UUID product = published(1000, 5);
		UUID orderId = placed(product, 2, 5990);
		this.jdbc.sql("UPDATE products SET price = 1200 WHERE id = :id").param("id", product).update();

		JsonNode order = json(this.client.get(orderId, this.token));

		assertThat(order.path("lines").get(0).path("unitPrice").asLong()).isEqualTo(1000);
		assertThat(order.path("lines").get(0).path("subtotal").asLong()).isEqualTo(2000);
		assertThat(order.path("total").asLong()).isEqualTo(5990);
	}

	@Test
	@DisplayName("FR-025: el detalle de una orden inexistente o de otro cliente responde 404")
	void shouldReturnNotFoundForMissingOrForeignOrder() {
		UUID foreign = seeded(UUID.randomUUID(), OrderStatus.PAID, published(1000, 5), 1);

		assertThat(this.client.get(UUID.randomUUID(), this.token).getStatus().value()).isEqualTo(404);
		assertThat(this.client.get(foreign, this.token).getStatus().value()).isEqualTo(404);
	}

	// --- helpers ---

	/** Orden insertada por JDBC en el instante actual del reloj; luego avanza 1 s para fijar el orden del listado. */
	private UUID seeded(UUID customer, OrderStatus status, UUID product, int quantity) {
		UUID id = this.orders.order(customer, EMAIL, status, this.mutableClock.instant(), Map.of(product, quantity),
				Map.of(product, 1000L));
		this.mutableClock.advance(Duration.ofSeconds(1));
		return id;
	}

	private UUID placed(UUID product, int quantity, long expectedTotal) {
		this.carts.line(this.carts.cart(this.customerId), product, quantity, 1);
		EntityExchangeResult<String> placed = this.client.place(expectedTotal, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private UUID published(long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), price, stock);
	}

}

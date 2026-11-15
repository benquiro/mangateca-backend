package com.mangateca.api.audit;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.audit.support.AuditTestClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import tools.jackson.databind.JsonNode;

/** US3: ajustes de stock y cambios administrativos de estado de orden quedan registrados; lo demás no (FR-008). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminAuditActivityIT {

	private static final String ADMIN_EMAIL = "ops@mangateca.example";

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

	private OrderClient orderClient;

	private PaymentNotificationClient webhooks;

	private AuditTestClient audit;

	private OrderTestData orders;

	private CartTestData carts;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private final UUID adminId = UUID.randomUUID();

	private String adminToken;

	private UUID productP;

	private UUID productQ;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.orderClient = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.audit = new AuditTestClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.adminToken = this.tokens.token(this.adminId.toString(), List.of("ADMIN"), ADMIN_EMAIL);
		this.productP = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000,
				30);
		this.productQ = CartTestData.publishedProduct(this.catalog, this.inventory, "Q " + UUID.randomUUID(), 1000,
				30);
	}

	@Test
	@DisplayName("US3-1: un ajuste de −2 por LOSS con nota deja STOCK_ADJUSTMENT con cantidades, motivo y nota")
	void stockAdjustmentIsRecorded() {
		EntityExchangeResult<String> adjusted = adjust(this.productP, -2, "LOSS", "Daño en bodega", 0);

		assertThat(adjusted.getStatus().value()).isEqualTo(201);
		JsonNode entries = entriesOf("PRODUCT", this.productP);
		assertThat(entries.path("content")).hasSize(1);
		JsonNode entry = entries.path("content").get(0);
		assertThat(entry.path("changeType").asString()).isEqualTo("STOCK_ADJUSTMENT");
		assertThat(entry.path("resource").path("type").asString()).isEqualTo("PRODUCT");
		assertThat(entry.path("resource").path("id").asString()).isEqualTo(this.productP.toString());
		assertThat(entry.path("actor").path("id").asString()).isEqualTo(this.adminId.toString());
		assertThat(entry.path("actor").path("email").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(entry.path("previousValue").asString()).isEqualTo("30");
		assertThat(entry.path("newValue").asString()).isEqualTo("28");
		assertThat(entry.path("reason").asString()).isEqualTo("LOSS");
		assertThat(entry.path("note").asString()).isEqualTo("Daño en bodega");
	}

	@Test
	@DisplayName("Edge Case: filtrar por un producto devuelve juntos su precio de creación y su ajuste de stock")
	void productFilterReturnsPriceAndStockEntriesTogether() {
		UUID product = createProductThroughTheApi();
		assertThat(adjust(product, 5, "RESTOCK", null, 0).getStatus().value()).isEqualTo(201);

		JsonNode entries = entriesOf("PRODUCT", product);

		List<String> types = new java.util.ArrayList<>();
		entries.path("content").forEach(entry -> types.add(entry.path("changeType").asString()));
		assertThat(types).containsExactlyInAnyOrder("PRODUCT_PRICE", "STOCK_ADJUSTMENT");
	}

	@Test
	@DisplayName("US3-2: PAID → SHIPPED con nota y SHIPPED → DELIVERED dejan ORDER_STATUS")
	void orderAdvancesAreRecorded() {
		UUID order = placedOrder(true);

		assertThat(this.orderClient.adminShip(order, "STARKEN", "STK-001", "Retira Starken", this.adminToken)
			.getStatus()
			.value()).isEqualTo(200);
		this.mutableClock.advance(Duration.ofSeconds(5));
		assertThat(this.orderClient.adminChangeStatus(order, "DELIVERED", this.adminToken).getStatus().value())
			.isEqualTo(200);

		JsonNode entries = entriesOf("ORDER", order);
		assertThat(entries.path("content")).hasSize(3);
		JsonNode delivered = entries.path("content").get(0);
		JsonNode shipped = entries.path("content").valueStream()
			.filter(e -> "ORDER_STATUS".equals(e.path("changeType").asString())
					&& "SHIPPED".equals(e.path("newValue").asString()))
			.findFirst()
			.orElseThrow();
		assertThat(shipped.path("changeType").asString()).isEqualTo("ORDER_STATUS");
		assertThat(shipped.path("resource").path("type").asString()).isEqualTo("ORDER");
		assertThat(shipped.path("previousValue").asString()).isEqualTo("PAID");
		assertThat(shipped.path("newValue").asString()).isEqualTo("SHIPPED");
		assertThat(shipped.path("note").asString()).isEqualTo("Retira Starken");
		assertThat(shipped.path("refundReference").isNull()).isTrue();
		assertThat(shipped.path("actor").path("email").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(delivered.path("previousValue").asString()).isEqualTo("SHIPPED");
		assertThat(delivered.path("newValue").asString()).isEqualTo("DELIVERED");
		assertThat(delivered.path("note").isNull()).isTrue();
	}

	@Test
	@DisplayName("US3-3: cancelar una orden pagada deja la referencia del reembolso y ningún ajuste de stock por la liberación")
	void adminCancellationOfAPaidOrderRecordsTheRefund() {
		UUID order = placedOrder(true);

		EntityExchangeResult<String> cancelled = this.orderClient.adminCancel(order, "PAID", "Pedido fraudulento",
				this.adminToken);

		assertThat(cancelled.getStatus().value()).isEqualTo(200);
		String refundReference = (String) this.orders.refunds(order).getFirst().get("gateway_reference");
		JsonNode entries = entriesOf("ORDER", order);
		assertThat(entries.path("content")).hasSize(1);
		JsonNode entry = entries.path("content").get(0);
		assertThat(entry.path("previousValue").asString()).isEqualTo("PAID");
		assertThat(entry.path("newValue").asString()).isEqualTo("CANCELLED");
		assertThat(entry.path("note").asString()).isEqualTo("Pedido fraudulento");
		assertThat(entry.path("refundReference").asString()).isEqualTo(refundReference).startsWith("sim_");
		assertThat(entriesOf("PRODUCT", this.productP).path("content")).isEmpty();
		assertThat(entriesOf("PRODUCT", this.productQ).path("content")).isEmpty();
	}

	@Test
	@DisplayName("US3-3: cancelar una orden pendiente no deja referencia de reembolso")
	void adminCancellationOfAPendingOrderHasNoRefund() {
		UUID order = placedOrder(false);

		EntityExchangeResult<String> cancelled = this.orderClient.adminCancel(order, "PENDING_PAYMENT",
				"Cliente lo pidió", this.adminToken);

		assertThat(cancelled.getStatus().value()).isEqualTo(200);
		JsonNode entry = entriesOf("ORDER", order).path("content").get(0);
		assertThat(entry.path("previousValue").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(entry.path("newValue").asString()).isEqualTo("CANCELLED");
		assertThat(entry.path("refundReference").isNull()).isTrue();
	}

	@Test
	@DisplayName("FR-008: reservar, pagar, cancelar el cliente y expirar no generan ninguna entrada")
	void automaticAndCustomerFlowsAreNotAudited() {
		UUID paid = placedOrder(true);
		UUID cancelledByCustomer = placedOrder(false);
		UUID expiring = placedOrder(false);
		String customerToken = this.tokens.token(this.customerOf(cancelledByCustomer).toString(),
				List.of("CUSTOMER"), "cliente@example.com");
		assertThat(this.orderClient.cancel(cancelledByCustomer, customerToken).getStatus().value()).isEqualTo(200);
		this.mutableClock.advance(Duration.ofMinutes(31));
		assertThat(this.expirationService.expireDue()).isGreaterThanOrEqualTo(1);
		assertThat(this.orders.status(expiring)).isEqualTo("CANCELLED");

		for (UUID order : List.of(paid, cancelledByCustomer, expiring)) {
			assertThat(entriesOf("ORDER", order).path("content")).as("orden " + order).isEmpty();
		}
		assertThat(entriesOf("PRODUCT", this.productP).path("content")).isEmpty();
		assertThat(entriesOf("PRODUCT", this.productQ).path("content")).isEmpty();
	}

	@Test
	@DisplayName("FR-006: una transición no permitida responde 409 y no deja ninguna entrada")
	void rejectedTransitionRecordsNothing() {
		UUID order = placedOrder(false);

		EntityExchangeResult<String> result = this.orderClient.adminShip(order, "CHILEXPRESS", "CHX-123456",
				this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(entriesOf("ORDER", order).path("content")).isEmpty();
	}

	private UUID createProductThroughTheApi() {
		String suffix = UUID.randomUUID().toString();
		UUID publisher = this.catalog.publisher("Editorial " + suffix);
		UUID author = this.catalog.author("Autor " + suffix);
		UUID genre = this.catalog.genre("Género " + suffix);
		String body = """
				{"title":"Producto %s","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":7990,\
				"coverUrl":"https://covers.example/cover.jpg"}""".formatted(suffix, author, publisher, genre);
		EntityExchangeResult<String> created = this.restClient.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.adminToken)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
		assertThat(created.getStatus().value()).isEqualTo(201);
		return UUID.fromString(AuditTestClient.json(created).path("id").asString());
	}

	private EntityExchangeResult<String> adjust(UUID product, int delta, String reason, String note, long version) {
		String body = note == null
				? "{\"delta\":%d,\"reason\":\"%s\",\"version\":%d}".formatted(delta, reason, version)
				: "{\"delta\":%d,\"reason\":\"%s\",\"note\":\"%s\",\"version\":%d}".formatted(delta, reason, note,
						version);
		return this.restClient.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.adminToken)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	/** Orden de 3000 (2 × P + 1 × Q) de un cliente nuevo; pagada si {@code pay}. */
	private UUID placedOrder(boolean pay) {
		UUID customer = UUID.randomUUID();
		String customerToken = this.tokens.token(customer.toString(), List.of("CUSTOMER"), "cliente@example.com");
		UUID cart = this.carts.cart(customer);
		this.carts.line(cart, this.productP, 2, 1);
		this.carts.line(cart, this.productQ, 1, 2);
		EntityExchangeResult<String> placed = this.orderClient.place(6990, validAddress(), customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());
		if (pay) {
			this.webhooks.payAndConfirm(this.orderClient, orderId, "tok_visa", customerToken);
		}
		return orderId;
	}

	private UUID customerOf(UUID orderId) {
		return this.jdbc.sql("SELECT customer_id FROM orders WHERE id = :id")
			.param("id", orderId)
			.query(UUID.class)
			.single();
	}

	private JsonNode entriesOf(String resourceType, UUID resourceId) {
		return this.audit.listOk(this.adminToken, "resourceType=" + resourceType + "&resourceId=" + resourceId);
	}

}

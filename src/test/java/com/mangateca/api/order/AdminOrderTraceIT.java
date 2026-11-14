package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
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

/**
 * 008 US3: cada avance del despacho queda con el administrador autor y la nota opcional; el administrador ve el
 * historial completo con autores y el cliente ve las notas sin autor (FR-011, FR-012, FR-013, FR-014, SC-003).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderTraceIT {

	private static final String X_EMAIL = "x-admin@example.com";

	private static final String Y_EMAIL = "y-admin@example.com";

	private static final String NOTE = "Despachado por Chilexpress 123";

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

	private CartTestData carts;

	private String adminX;

	private String adminY;

	private UUID customer;

	private String customerToken;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.orders = new OrderTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		this.orders.clear();
		this.carts.clear();
		catalog.clear();
		this.adminX = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), X_EMAIL);
		this.adminY = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), Y_EMAIL);
		this.customer = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.product = CartTestData.publishedProduct(catalog, new InventoryTestData(this.jdbc), "P " + UUID.randomUUID(),
				1000, 7);
	}

	@Test
	@DisplayName("US3 escenario «Avanzar el despacho con nota»: SHIPPED con autor y nota; el cliente ve la nota sin adminEmail")
	void shouldShipWithNote() {
		UUID orderId = paidOrder();

		EntityExchangeResult<String> result = advance(orderId, "SHIPPED", NOTE, this.adminX);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(json(result).path("status").asString()).isEqualTo("SHIPPED");
		JsonNode last = last(json(this.client.adminGet(orderId, this.adminX)));
		assertThat(last.path("status").asString()).isEqualTo("SHIPPED");
		assertThat(last.path("changedAt").asString()).isNotBlank();
		assertThat(last.path("adminEmail").asString()).isEqualTo(X_EMAIL);
		assertThat(last.path("note").asString()).isEqualTo(NOTE);

		EntityExchangeResult<String> own = this.client.get(orderId, this.customerToken);
		assertThat(own.getStatus().value()).isEqualTo(200);
		assertThat(last(json(own)).path("note").asString()).isEqualTo(NOTE);
		assertThat(own.getResponseBody()).doesNotContain("adminEmail").doesNotContain(X_EMAIL);
	}

	@Test
	@DisplayName("US3 escenario «Avanzar el despacho sin nota»: DELIVERED con adminEmail y note = null")
	void shouldDeliverWithoutNote() {
		UUID orderId = paidOrder();
		assertThat(advance(orderId, "SHIPPED", NOTE, this.adminX).getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> result = advance(orderId, "DELIVERED", null, this.adminX);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode last = last(json(this.client.adminGet(orderId, this.adminX)));
		assertThat(last.path("status").asString()).isEqualTo("DELIVERED");
		assertThat(last.path("adminEmail").asString()).isEqualTo(X_EMAIL);
		assertThat(last.has("note")).isTrue();
		assertThat(last.path("note").isNull()).isTrue();
	}

	@Test
	@DisplayName("US3 escenario «Historial completo visto por el administrador»: orden cronológica; X e Y con su correo, creación y pago sin autor")
	void shouldShowFullHistoryToAdmin() {
		UUID orderId = paidOrder();
		this.mutableClock.advance(Duration.ofMinutes(1));
		assertThat(advance(orderId, "SHIPPED", null, this.adminX).getStatus().value()).isEqualTo(200);
		this.mutableClock.advance(Duration.ofMinutes(1));
		assertThat(advance(orderId, "DELIVERED", null, this.adminY).getStatus().value()).isEqualTo(200);

		JsonNode history = json(this.client.adminGet(orderId, this.adminY)).path("statusHistory");

		assertThat(statuses(history)).containsExactly("PENDING_PAYMENT", "PAID", "SHIPPED", "DELIVERED");
		for (int i = 1; i < history.size(); i++) {
			assertThat(Instant.parse(history.get(i).path("changedAt").asString()))
				.isAfterOrEqualTo(Instant.parse(history.get(i - 1).path("changedAt").asString()));
		}
		assertThat(history.get(0).path("adminEmail").isNull()).isTrue();
		assertThat(history.get(1).path("adminEmail").isNull()).isTrue();
		assertThat(history.get(2).path("adminEmail").asString()).isEqualTo(X_EMAIL);
		assertThat(history.get(3).path("adminEmail").asString()).isEqualTo(Y_EMAIL);
	}

	@Test
	@DisplayName("Edge Cases / FR-014: el historial previo a la feature se muestra sin autor ni nota")
	void shouldShowLegacyHistoryWithoutAuthorOrNote() {
		UUID orderId = this.orders.order(this.customer, "ana@example.com", OrderStatus.DELIVERED,
				this.mutableClock.instant(), Map.of(this.product, 1), Map.of(this.product, 1000L));

		EntityExchangeResult<String> admin = this.client.adminGet(orderId, this.adminX);
		EntityExchangeResult<String> own = this.client.get(orderId, this.customerToken);

		assertThat(admin.getStatus().value()).isEqualTo(200);
		assertThat(own.getStatus().value()).isEqualTo(200);
		for (JsonNode change : json(admin).path("statusHistory")) {
			assertThat(change.path("adminEmail").isNull()).isTrue();
			assertThat(change.path("note").isNull()).isTrue();
		}
		for (JsonNode change : json(own).path("statusHistory")) {
			assertThat(change.path("note").isNull()).isTrue();
		}
		assertThat(statuses(json(admin).path("statusHistory"))).containsExactly("PENDING_PAYMENT", "PAID", "SHIPPED",
				"DELIVERED");
	}

	// --- helpers ---

	/** Orden 2 × P creada y pagada por HTTP como CUSTOMER. */
	private UUID paidOrder() {
		this.carts.line(this.carts.cart(this.customer), this.product, 2, 1);
		EntityExchangeResult<String> placed = this.client.place(5990, validAddress(), this.customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());
		this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.customerToken);
		return orderId;
	}

	private EntityExchangeResult<String> advance(UUID orderId, String status, @Nullable String note, String token) {
		if ("SHIPPED".equals(status)) {
			return this.client.adminShip(orderId, "CHILEXPRESS", "CHX-123456", note, token);
		}
		String body = note == null ? "{\"status\":\"" + status + "\"}"
				: "{\"status\":\"" + status + "\",\"note\":\"" + note + "\"}";
		return this.client.adminUpdateStatus(orderId, body, token);
	}

	private static JsonNode last(JsonNode order) {
		JsonNode history = order.path("statusHistory");
		return history.get(history.size() - 1);
	}

	private static List<String> statuses(JsonNode history) {
		List<String> statuses = new ArrayList<>();
		for (JsonNode change : history) {
			statuses.add(change.path("status").asString());
		}
		return statuses;
	}

}

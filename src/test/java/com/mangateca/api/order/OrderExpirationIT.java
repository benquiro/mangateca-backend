package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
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
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.scheduling.OrderExpirationJob;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;

/**
 * US5: el sistema expira las órdenes impagas con el plazo vencido y devuelve su stock una sola vez (FR-014, FR-015,
 * FR-017, FR-022; SC-003; research R7). El job no corre en tests: se llama a {@code expireDue()} directamente.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderExpirationIT {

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
	private OrderExpirationService expirationService;

	@Autowired
	private ApplicationContext context;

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
	@DisplayName("US5 escenario: Una orden impaga expira → CANCELLED/EXPIRED, stock devuelto con un RELEASE y el cambio en el historial")
	void shouldExpireOverdueOrder() {
		UUID product = published(2);
		UUID orderId = placedOrder(product, 2);
		assertThat(stock(product)).isZero();
		this.mutableClock.advance(Duration.ofMinutes(31));
		Instant expiredAt = this.mutableClock.instant();

		int expired = this.expirationService.expireDue();

		assertThat(expired).isEqualTo(1);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(stock(product)).isEqualTo(2);
		assertThat(this.orders.movements(product, "RELEASE")).singleElement().satisfies(movement -> {
			assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2);
			assertThat(movement.get("order_id")).isEqualTo(orderId);
			assertThat(movement.get("admin_id")).isNull();
		});
		List<Map<String, Object>> history = history(orderId);
		assertThat(history).extracting(change -> change.get("status")).containsExactly("PENDING_PAYMENT", "CANCELLED");
		Map<String, Object> cancelled = history.get(1);
		assertThat(cancelled.get("cancellation_reason")).isEqualTo("EXPIRED");
		assertThat(((Timestamp) cancelled.get("changed_at")).toInstant()).isEqualTo(expiredAt);
	}

	@Test
	@DisplayName("US5 escenario: Una orden dentro de plazo no expira → sigue PENDING_PAYMENT y el stock no cambia")
	void shouldNotExpireOrderWithinDeadline() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 2);
		this.mutableClock.advance(Duration.ofMinutes(29));

		int expired = this.expirationService.expireDue();

		assertThat(expired).isZero();
		assertThat(this.orders.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(stock(product)).isEqualTo(3);
		assertThat(this.orders.movements(product, "RELEASE")).isEmpty();
	}

	@Test
	@DisplayName("US5 escenario: Una orden pagada no expira → sigue PAID dos horas después")
	void shouldNotExpirePaidOrder() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 1);
		this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.token);
		this.mutableClock.advance(Duration.ofHours(2));

		int expired = this.expirationService.expireDue();

		assertThat(expired).isZero();
		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(stock(product)).isEqualTo(4);
		assertThat(this.orders.movements(product, "RELEASE")).isEmpty();
	}

	@Test
	@DisplayName("FR-015: expirar dos veces devuelve el stock una sola vez")
	void shouldReleaseStockOnlyOnce() {
		UUID product = published(3);
		UUID orderId = placedOrder(product, 2);
		this.mutableClock.advance(Duration.ofMinutes(31));

		int first = this.expirationService.expireDue();
		int second = this.expirationService.expireDue();

		assertThat(first).isEqualTo(1);
		assertThat(second).isZero();
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.movements(product, "RELEASE")).hasSize(1);
		assertThat(stock(product)).isEqualTo(3);
	}

	@Test
	@DisplayName("Research R7: 101 órdenes vencidas se expiran todas en una llamada (lotes de 100)")
	void shouldExpireAllOverdueOrdersAcrossBatches() {
		UUID product = published(5);
		List<UUID> ids = new ArrayList<>();
		for (int i = 0; i < 101; i++) {
			ids.add(this.orders.order(this.customerId, EMAIL, OrderStatus.PENDING_PAYMENT, this.mutableClock.instant(),
					Map.of(product, 1), Map.of(product, 1000L)));
		}
		this.mutableClock.advance(Duration.ofMinutes(31));

		int expired = this.expirationService.expireDue();

		assertThat(expired).isEqualTo(101);
		assertThat(ids).allSatisfy(id -> {
			assertThat(this.orders.status(id)).isEqualTo("CANCELLED");
			assertThat(this.orders.cancellationReason(id)).isEqualTo("EXPIRED");
		});
	}

	@Test
	@DisplayName("FR-014: con mangateca.orders.expiration.enabled=false (perfil test) el job no se registra")
	void shouldNotRegisterJobWhenDisabled() {
		assertThat(this.context.getEnvironment().getProperty("mangateca.orders.expiration.enabled")).isEqualTo("false");
		assertThat(this.context.getBeanNamesForType(OrderExpirationJob.class)).isEmpty();
	}

	// --- helpers ---

	/** Orden creada por HTTP desde el carrito: descuenta el stock. */
	private UUID placedOrder(UUID productId, int quantity) {
		this.carts.line(this.carts.cart(this.customerId), productId, quantity, 1);
		EntityExchangeResult<String> placed = this.client.place(1000L * quantity + 3990L, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private List<Map<String, Object>> history(UUID orderId) {
		return this.jdbc.sql("SELECT * FROM order_status_changes WHERE order_id = :id ORDER BY sequence")
			.param("id", orderId)
			.query()
			.listOfRows();
	}

	private UUID published(int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, stock);
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

}

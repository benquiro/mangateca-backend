package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.HttpMethod;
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

/**
 * Integración de órdenes con inventario: movimientos ORDER y RELEASE en el historial, ajustes concurrentes del
 * administrador y stock apartado visible para todos (FR-022, FR-023, FR-027; SC-006; Edge Cases).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderInventoryIT {

	private static final String EMAIL = "cliente@example.com";

	private static final UUID ADMIN_ID = UUID.randomUUID();

	private static final String ADMIN_EMAIL = "admin@example.com";

	private static final String STALE = "urn:mangateca:problem:stale-stock-version";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	private OrderClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.client = new OrderClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		new OrderTestData(this.jdbc).clear();
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
		this.adminToken = this.tokens.token(ADMIN_ID.toString(), List.of("ADMIN"), ADMIN_EMAIL);
	}

	@Test
	@DisplayName("FR-022, FR-027: crear la orden registra un movimiento ORDER -2 con orderId y sin administrador")
	void shouldExposeOrderMovement() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 2);

		JsonNode movement = movements(product).get(0);

		assertThat(movement.path("reason").asString()).isEqualTo("ORDER");
		assertThat(movement.path("delta").asInt()).isEqualTo(-2);
		assertThat(movement.path("quantityAfter").asInt()).isEqualTo(3);
		assertThat(movement.path("orderId").asString()).isEqualTo(orderId.toString());
		assertThat(movement.path("adminId").isNull()).isTrue();
		assertThat(movement.path("adminEmail").isNull()).isTrue();
	}

	@Test
	@DisplayName("FR-022, FR-027: cancelar la orden registra un movimiento RELEASE +2 con el mismo orderId")
	void shouldExposeReleaseMovement() {
		UUID product = published(5);
		UUID orderId = placedOrder(product, 2);
		assertThat(this.client.cancel(orderId, this.token).getStatus().value()).isEqualTo(200);

		JsonNode movements = movements(product);

		assertThat(movements).hasSize(2);
		JsonNode release = movements.get(0);
		assertThat(release.path("reason").asString()).isEqualTo("RELEASE");
		assertThat(release.path("delta").asInt()).isEqualTo(2);
		assertThat(release.path("quantityAfter").asInt()).isEqualTo(5);
		assertThat(release.path("orderId").asString()).isEqualTo(orderId.toString());
		assertThat(release.path("adminId").isNull()).isTrue();
		assertThat(release.path("adminEmail").isNull()).isTrue();
		assertThat(movements.get(1).path("reason").asString()).isEqualTo("ORDER");
	}

	@Test
	@DisplayName("FR-023: un ajuste con la versión leída antes de la orden → 409 stale-stock-version; con la nueva → aplicado")
	void shouldRejectAdjustmentWithVersionReadBeforeOrder() {
		UUID product = published(5);
		long before = version(product);
		placedOrder(product, 2);

		EntityExchangeResult<String> stale = adjust(product, 1, before);

		assertThat(stale.getStatus().value()).isEqualTo(409);
		assertThat(json(stale).path("type").asString()).isEqualTo(STALE);
		assertThat(stock(product)).isEqualTo(3);

		EntityExchangeResult<String> fresh = adjust(product, 1, version(product));

		assertThat(fresh.getStatus().value()).isEqualTo(201);
		assertThat(stock(product)).isEqualTo(4);
	}

	@Test
	@DisplayName("FR-027: los ajustes del administrador conservan adminId y adminEmail y tienen orderId null")
	void shouldKeepAdminFieldsOnAdjustments() {
		UUID product = published(5);
		placedOrder(product, 2);
		assertThat(adjust(product, 1, version(product)).getStatus().value()).isEqualTo(201);

		JsonNode adjustment = movements(product).get(0);

		assertThat(adjustment.path("reason").asString()).isEqualTo("CORRECTION");
		assertThat(adjustment.path("adminId").asString()).isEqualTo(ADMIN_ID.toString());
		assertThat(adjustment.path("adminEmail").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(adjustment.path("orderId").isNull()).isTrue();
	}

	@Test
	@DisplayName("Edge Cases: tras crear la orden, la disponibilidad pública y el carrito de otro cliente ven el stock apartado")
	void shouldShowReservedStockToEveryone() {
		UUID product = published(2);
		UUID otherCustomer = UUID.randomUUID();
		this.carts.line(this.carts.cart(otherCustomer), product, 1, 1);
		placedOrder(product, 2);

		EntityExchangeResult<String> availability = this.client.exchange(HttpMethod.GET,
				"/api/v1/stock-availabilities?productIds=" + product, null, null);
		String otherToken = this.tokens.token(otherCustomer.toString(), List.of("CUSTOMER"), "otro@example.com");
		EntityExchangeResult<String> otherCart = this.client.exchange(HttpMethod.GET, "/api/v1/carts/me", null,
				otherToken);

		assertThat(availability.getStatus().value()).isEqualTo(200);
		assertThat(json(availability).get(0).path("available").asBoolean()).isFalse();
		assertThat(otherCart.getStatus().value()).isEqualTo(200);
		assertThat(json(otherCart).path("items").get(0).path("status").asString()).isEqualTo("OUT_OF_STOCK");
		assertThat(json(otherCart).path("total").asLong()).isZero();
	}

	// --- helpers ---

	/** Orden creada por HTTP desde el carrito: descuenta el stock. */
	private UUID placedOrder(UUID productId, int quantity) {
		this.carts.line(this.carts.cart(this.customerId), productId, quantity, 1);
		EntityExchangeResult<String> placed = this.client.place(1000L * quantity + 3990L, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private JsonNode movements(UUID productId) {
		EntityExchangeResult<String> result = this.client.exchange(HttpMethod.GET,
				"/api/v1/admin/products/" + productId + "/stock-movements", null, this.adminToken);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return json(result).path("content");
	}

	private EntityExchangeResult<String> adjust(UUID productId, int delta, long version) {
		return this.client.exchange(HttpMethod.POST, "/api/v1/admin/products/" + productId + "/stock-movements",
				"{\"delta\":%d,\"reason\":\"CORRECTION\",\"version\":%d}".formatted(delta, version), this.adminToken);
	}

	private UUID published(int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, stock);
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

	private long version(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("version")).longValue();
	}

}

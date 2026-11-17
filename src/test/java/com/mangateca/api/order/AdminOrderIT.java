package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;

/** US6: el administrador lista y consulta todas las órdenes y avanza el despacho (FR-016, FR-017, FR-020, FR-021). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderIT {

	private static final String EMAIL_A = "a@example.com";

	private static final String EMAIL_B = "b@example.com";

	private static final String STATUS_CONFLICT = "urn:mangateca:problem:order-status-conflict";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	private OrderClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID customerA;

	private UUID customerB;

	private String adminToken;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		new CartTestData(this.jdbc).clear();
		this.catalog.clear();
		this.customerA = UUID.randomUUID();
		this.customerB = UUID.randomUUID();
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
		this.product = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 10);
	}

	@Test
	@DisplayName("US6 escenario: Listar todas las órdenes → las de A y B, de la más reciente a la más antigua, con customerId y customerEmail")
	void shouldListAllOrdersNewestFirst() {
		Instant base = this.mutableClock.instant().truncatedTo(ChronoUnit.MILLIS);
		UUID oldestA = order(this.customerA, EMAIL_A, OrderStatus.PAID, base.minus(Duration.ofHours(3)));
		UUID middleB = order(this.customerB, EMAIL_B, OrderStatus.PENDING_PAYMENT, base.minus(Duration.ofHours(2)));
		UUID newestA = order(this.customerA, EMAIL_A, OrderStatus.SHIPPED, base.minus(Duration.ofHours(1)));

		EntityExchangeResult<String> result = this.client.adminList("", this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode content = json(result).path("content");
		assertThat(ids(content)).containsExactly(newestA, middleB, oldestA);
		assertThat(content.get(0).path("customerId").asString()).isEqualTo(this.customerA.toString());
		assertThat(content.get(0).path("customerEmail").asString()).isEqualTo(EMAIL_A);
		assertThat(content.get(1).path("customerId").asString()).isEqualTo(this.customerB.toString());
		assertThat(content.get(1).path("customerEmail").asString()).isEqualTo(EMAIL_B);
		assertThat(json(result).path("page").path("totalElements").asLong()).isEqualTo(3);
	}

	@Test
	@DisplayName("US6 escenario: Filtrar órdenes por estado → status=PAID devuelve solo las PAID")
	void shouldFilterByStatus() {
		Instant base = this.mutableClock.instant();
		UUID paid = order(this.customerA, EMAIL_A, OrderStatus.PAID, base.minus(Duration.ofHours(3)));
		order(this.customerB, EMAIL_B, OrderStatus.SHIPPED, base.minus(Duration.ofHours(2)));
		order(this.customerA, EMAIL_A, OrderStatus.CANCELLED, base.minus(Duration.ofHours(1)));

		EntityExchangeResult<String> result = this.client.adminList("status=PAID", this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode content = json(result).path("content");
		assertThat(ids(content)).containsExactly(paid);
		assertThat(content.get(0).path("status").asString()).isEqualTo("PAID");
	}

	static Stream<Arguments> dispatchSteps() {
		return Stream.of(Arguments.of(OrderStatus.PAID, OrderStatus.SHIPPED),
				Arguments.of(OrderStatus.SHIPPED, OrderStatus.DELIVERED));
	}

	@ParameterizedTest(name = "{0} → {1}")
	@MethodSource("dispatchSteps")
	@DisplayName("US6 escenario: Avanzar el despacho → 200 con el estado nuevo y el cambio en statusHistory con su changedAt")
	void shouldAdvanceDispatch(OrderStatus from, OrderStatus to) {
		UUID orderId = order(this.customerA, EMAIL_A, from, this.mutableClock.instant().minus(Duration.ofHours(1)));
		int historyBefore = historySize(orderId);
		Instant changedAt = this.mutableClock.instant();

		EntityExchangeResult<String> result = to == OrderStatus.SHIPPED
				? this.client.adminShip(orderId, "CHILEXPRESS", "CHX-123456", this.adminToken)
				: this.client.adminChangeStatus(orderId, to.name(), this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.path("status").asString()).isEqualTo(to.name());
		JsonNode history = order.path("statusHistory");
		assertThat(history).hasSize(historyBefore + 1);
		JsonNode last = history.get(history.size() - 1);
		assertThat(last.path("status").asString()).isEqualTo(to.name());
		assertThat(Instant.parse(last.path("changedAt").asString())).isCloseTo(changedAt,
				within(1, ChronoUnit.MILLIS));
		assertThat(this.orders.status(orderId)).isEqualTo(to.name());
		assertThat(historySize(orderId)).isEqualTo(historyBefore + 1);
	}

	static Stream<Arguments> invalidTransitions() {
		return Stream.of(Arguments.of(OrderStatus.PENDING_PAYMENT, OrderStatus.SHIPPED),
				Arguments.of(OrderStatus.PAID, OrderStatus.DELIVERED),
				Arguments.of(OrderStatus.DELIVERED, OrderStatus.SHIPPED),
				Arguments.of(OrderStatus.CANCELLED, OrderStatus.SHIPPED));
	}

	@ParameterizedTest(name = "{0} → {1}")
	@MethodSource("invalidTransitions")
	@DisplayName("US6 escenario: Transición de estado inválida → 409 order-status-conflict; estado e historial sin cambios")
	void shouldRejectInvalidTransition(OrderStatus from, OrderStatus to) {
		UUID orderId = order(this.customerA, EMAIL_A, from, this.mutableClock.instant().minus(Duration.ofMinutes(5)));
		int historyBefore = historySize(orderId);

		EntityExchangeResult<String> result = to == OrderStatus.SHIPPED
				? this.client.adminShip(orderId, "CHILEXPRESS", "CHX-123456", this.adminToken)
				: this.client.adminChangeStatus(orderId, to.name(), this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo(from.name());
		assertThat(historySize(orderId)).isEqualTo(historyBefore);
	}

	@Test
	@DisplayName("FR-020: el detalle de cualquier orden incluye customerId y customerEmail")
	void shouldGetAnyOrderWithCustomer() {
		UUID orderId = order(this.customerB, EMAIL_B, OrderStatus.PAID, this.mutableClock.instant());

		EntityExchangeResult<String> result = this.client.adminGet(orderId, this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode order = json(result);
		assertThat(order.path("id").asString()).isEqualTo(orderId.toString());
		assertThat(order.path("customerId").asString()).isEqualTo(this.customerB.toString());
		assertThat(order.path("customerEmail").asString()).isEqualTo(EMAIL_B);
		assertThat(order.path("lines")).hasSize(1);
		assertThat(order.path("lines").get(0).path("coverUrl").asString()).as("punto 19")
			.isEqualTo("https://covers.example/cover.jpg");
		assertThat(order.path("paymentAttempts")).hasSize(1);
	}

	@Test
	@DisplayName("FR-020 / FR-021: una orden inexistente responde 404 en el detalle y en el cambio de estado")
	void shouldReturnNotFoundForMissingOrder() {
		UUID missing = UUID.randomUUID();

		assertThat(this.client.adminGet(missing, this.adminToken).getStatus().value()).isEqualTo(404);
		assertThat(this.client.adminShip(missing, "CHILEXPRESS", "CHX-123456", this.adminToken).getStatus().value())
			.isEqualTo(404);
	}

	// --- helpers ---

	private UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt) {
		return this.orders.order(customerId, email, status, createdAt, Map.of(this.product, 1),
				Map.of(this.product, 1000L));
	}

	private int historySize(UUID orderId) {
		return this.jdbc.sql("SELECT count(*) FROM order_status_changes WHERE order_id = :id")
			.param("id", orderId)
			.query(Integer.class)
			.single();
	}

	private static List<UUID> ids(JsonNode content) {
		List<UUID> ids = new ArrayList<>();
		for (JsonNode item : content) {
			ids.add(UUID.fromString(item.path("id").asString()));
		}
		return ids;
	}

}

package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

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
import com.mangateca.api.order.support.ReturnTestSupport;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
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
import tools.jackson.databind.JsonNode;

/**
 * 034 US11, escenarios 1 a 4 (FR-025, FR-026): crear la solicitud, plazo de 10 días con el límite exacto, unidades ya
 * incluidas y rechazo que las libera. Reloj fijo; los pedidos entregados se insertan con la entrega en un instante conocido.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReturnRequestIT {

	private static final Instant DELIVERED_AT = Instant.parse("2026-11-01T12:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	private OrderClient client;

	private ReturnTestSupport returns;

	private OrderTestData orders;

	private UUID customer;

	private String customerToken;

	private String adminToken;

	private UUID productA;

	private UUID productB;

	@BeforeEach
	void setUp() {
		this.client = new OrderClient(this.restClient);
		this.returns = new ReturnTestSupport(this.client, this.jdbc);
		this.orders = new OrderTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		carts.clear();
		catalog.clear();
		this.clock.set(DELIVERED_AT.plus(Duration.ofDays(1)));
		this.customer = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
		this.productA = CartTestData.publishedProduct(catalog, inventory, "A " + UUID.randomUUID(), 1050, 5);
		this.productB = CartTestData.publishedProduct(catalog, inventory, "B " + UUID.randomUUID(), 300, 5);
	}

	/** Orden en {@code status} cuya entrega (si la hay) ocurrió en {@link #DELIVERED_AT}: A×2 a 1050 y B×3 a 300. */
	private UUID order(UUID owner, OrderStatus status) {
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		quantities.put(this.productA, 2);
		quantities.put(this.productB, 3);
		Map<UUID, Long> prices = Map.of(this.productA, 1050L, this.productB, 300L);
		Instant paidAt = DELIVERED_AT.minus(Duration.ofDays(2));
		return this.orders.order(owner, "ana@example.com", status, paidAt.minus(Duration.ofHours(1)), paidAt,
				quantities, prices, Map.of(this.productA, "Uno", this.productB, "Dos"));
	}

	private Map<UUID, Integer> units(UUID orderId, int first, int second) {
		List<UUID> lines = this.returns.lineIds(orderId);
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		if (first > 0) {
			quantities.put(lines.get(0), first);
		}
		if (second > 0) {
			quantities.put(lines.get(1), second);
		}
		return quantities;
	}

	private EntityExchangeResult<String> create(UUID orderId, Map<UUID, Integer> quantities) {
		return this.returns.create(orderId, ReturnTestSupport.createBody("DAMAGED", "Llegó roto", quantities),
				this.customerToken);
	}

	@Test
	@DisplayName("escenario 1: pedido propio entregado hace 10 días o menos ⇒ 201 PENDING con el importe de las líneas, visible en getOrder.returnRequests")
	void shouldCreatePendingRequestVisibleInOrderDetail() {
		UUID orderId = order(this.customer, OrderStatus.DELIVERED);
		Map<UUID, Integer> quantities = units(orderId, 1, 2);

		EntityExchangeResult<String> created = create(orderId, quantities);

		assertThat(created.getStatus().value()).isEqualTo(201);
		JsonNode body = json(created);
		assertThat(body.path("status").asString()).isEqualTo("PENDING");
		assertThat(body.path("reason").asString()).isEqualTo("DAMAGED");
		assertThat(body.path("comment").asString()).isEqualTo("Llegó roto");
		assertThat(body.path("refundAmount").asLong()).isEqualTo(1050 + 2 * 300);
		assertThat(body.path("orderId").asString()).isEqualTo(orderId.toString());
		assertThat(body.path("lines")).hasSize(2);
		assertThat(body.path("lines").get(0).path("title").asString()).isEqualTo("Uno");
		assertThat(body.path("lines").get(0).path("unitPrice").asLong()).isEqualTo(1050);
		assertThat(body.path("lines").get(1).path("quantity").asInt()).isEqualTo(2);
		assertThat(body.path("adminComment").isNull()).isTrue();
		assertThat(body.path("decidedAt").isNull()).isTrue();
		assertThat(body.path("customer").isNull()).isTrue();
		assertThat(body.path("decidedBy").isNull()).isTrue();

		JsonNode order = json(this.client.get(orderId, this.customerToken));
		assertThat(order.path("returnRequests")).hasSize(1);
		assertThat(order.path("returnRequests").get(0).path("id").asString()).isEqualTo(body.path("id").asString());
		assertThat(order.path("returnRequests").get(0).path("status").asString()).isEqualTo("PENDING");
		assertThat(order.path("returnRequests").get(0).path("customer").isNull()).isTrue();
		assertThat(order.path("returnRequests").get(0).path("decidedBy").isNull()).isTrue();
		assertThat(order.path("lines").get(0).path("id").asString()).isEqualTo(units(orderId, 1, 0).keySet().iterator().next().toString());
	}

	@Test
	@DisplayName("un pedido sin solicitudes publica returnRequests como lista vacía")
	void shouldPublishEmptyReturnRequests() {
		UUID orderId = order(this.customer, OrderStatus.DELIVERED);

		JsonNode order = json(this.client.get(orderId, this.customerToken));

		assertThat(order.path("returnRequests").isArray()).isTrue();
		assertThat(order.path("returnRequests")).isEmpty();
	}

	@Test
	@DisplayName("escenario 2: no entregado ⇒ 409 order-not-delivered; de otro cliente ⇒ 404; no se crea ninguna solicitud")
	void shouldRejectNotDeliveredAndForeignOrders() {
		UUID shipped = order(this.customer, OrderStatus.SHIPPED);
		UUID foreign = order(UUID.randomUUID(), OrderStatus.DELIVERED);

		EntityExchangeResult<String> notDelivered = create(shipped, units(shipped, 1, 0));
		EntityExchangeResult<String> notOwned = create(foreign, units(foreign, 1, 0));

		assertThat(notDelivered.getStatus().value()).isEqualTo(409);
		assertThat(json(notDelivered).path("type").asString()).isEqualTo("urn:mangateca:problem:order-not-delivered");
		assertThat(notOwned.getStatus().value()).isEqualTo(404);
		assertThat(this.returns.count(shipped)).isZero();
		assertThat(this.returns.count(foreign)).isZero();
	}

	@Test
	@DisplayName("escenario 2: límite exacto del plazo: 10 días tras la entrega ⇒ 201; 10 días + 1 s ⇒ 409 return-window-closed")
	void shouldHonorExactWindowBoundary() {
		UUID orderId = order(this.customer, OrderStatus.DELIVERED);

		this.clock.set(DELIVERED_AT.plus(Duration.ofDays(10)).plusSeconds(1));
		EntityExchangeResult<String> late = create(orderId, units(orderId, 1, 0));
		this.clock.set(DELIVERED_AT.plus(Duration.ofDays(10)));
		EntityExchangeResult<String> onTime = create(orderId, units(orderId, 1, 0));

		assertThat(late.getStatus().value()).isEqualTo(409);
		assertThat(json(late).path("type").asString()).isEqualTo("urn:mangateca:problem:return-window-closed");
		assertThat(onTime.getStatus().value()).isEqualTo(201);
		assertThat(this.returns.count(orderId)).isEqualTo(1);
	}

	@Test
	@DisplayName("escenario 3: las mismas unidades en una solicitud pendiente, aceptada, reembolsada o con reembolso fallido ⇒ 409 return-units-unavailable")
	void shouldRejectUnitsAlreadyCommitted() {
		for (String status : List.of("PENDING", "ACCEPTED", "REFUNDED", "REFUND_FAILED")) {
			UUID orderId = order(this.customer, OrderStatus.DELIVERED);
			UUID firstLine = this.returns.lineIds(orderId).get(0);
			this.returns.insert(orderId, this.customer, status, 2100, Map.of(firstLine, 2), DELIVERED_AT);

			EntityExchangeResult<String> again = create(orderId, units(orderId, 1, 0));

			assertThat(again.getStatus().value()).as(status).isEqualTo(409);
			assertThat(json(again).path("type").asString()).as(status)
				.isEqualTo("urn:mangateca:problem:return-units-unavailable");
			assertThat(this.returns.count(orderId)).as(status).isEqualTo(1);
			assertThat(create(orderId, units(orderId, 0, 1)).getStatus().value()).as(status + " otra línea").isEqualTo(201);
		}
	}

	@Test
	@DisplayName("escenario 3: devolver parte de las unidades deja libres las restantes; pedir más que las libres ⇒ 409")
	void shouldTrackRemainingUnitsPerLine() {
		UUID orderId = order(this.customer, OrderStatus.DELIVERED);

		assertThat(create(orderId, units(orderId, 1, 0)).getStatus().value()).isEqualTo(201);
		assertThat(create(orderId, units(orderId, 2, 0)).getStatus().value()).isEqualTo(409);
		assertThat(create(orderId, units(orderId, 1, 0)).getStatus().value()).isEqualTo(201);
		assertThat(create(orderId, units(orderId, 1, 0)).getStatus().value()).isEqualTo(409);
		assertThat(this.returns.count(orderId)).isEqualTo(2);
	}

	@Test
	@DisplayName("escenario 4: una solicitud rechazada con comentario libera sus unidades")
	void shouldReleaseUnitsOfRejectedRequest() {
		UUID orderId = order(this.customer, OrderStatus.DELIVERED);
		UUID requestId = UUID.fromString(json(create(orderId, units(orderId, 2, 3))).path("id").asString());
		assertThat(create(orderId, units(orderId, 1, 0)).getStatus().value()).isEqualTo(409);

		EntityExchangeResult<String> rejected = this.returns.decide(requestId, "REJECTED", "Fuera de plazo de garantía",
				this.adminToken);

		assertThat(rejected.getStatus().value()).isEqualTo(200);
		assertThat(json(rejected).path("status").asString()).isEqualTo("REJECTED");
		assertThat(json(rejected).path("adminComment").asString()).isEqualTo("Fuera de plazo de garantía");
		this.clock.advance(Duration.ofMinutes(1));
		assertThat(create(orderId, units(orderId, 2, 3)).getStatus().value()).isEqualTo(201);
		JsonNode order = json(this.client.get(orderId, this.customerToken));
		assertThat(order.path("returnRequests")).hasSize(2);
		assertThat(order.path("returnRequests").get(0).path("status").asString()).isEqualTo("REJECTED");
		assertThat(order.path("returnRequests").get(1).path("status").asString()).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("cantidad mayor que la comprada, línea ajena o repetida, motivo fuera de la lista, comentario > 1.000 y sin líneas ⇒ 400 y nada se crea")
	void shouldRejectInvalidBodies() {
		UUID orderId = order(this.customer, OrderStatus.DELIVERED);
		UUID firstLine = this.returns.lineIds(orderId).get(0);
		String tooMany = ReturnTestSupport.createBody("DAMAGED", null, Map.of(firstLine, 3));
		String foreignLine = ReturnTestSupport.createBody("DAMAGED", null, Map.of(UUID.randomUUID(), 1));
		String zero = ReturnTestSupport.createBody("DAMAGED", null, Map.of(firstLine, 0));
		String badReason = ReturnTestSupport.createBody("BROKEN", null, Map.of(firstLine, 1));
		String longComment = ReturnTestSupport.createBody("DAMAGED", "x".repeat(1001), Map.of(firstLine, 1));
		String noLines = "{\"reason\":\"DAMAGED\",\"lines\":[]}";
		String duplicate = "{\"reason\":\"DAMAGED\",\"lines\":[{\"orderLineId\":\"" + firstLine
				+ "\",\"quantity\":1},{\"orderLineId\":\"" + firstLine + "\",\"quantity\":1}]}";

		for (String body : List.of(tooMany, foreignLine, zero, badReason, longComment, noLines, duplicate)) {
			EntityExchangeResult<String> result = this.returns.create(orderId, body, this.customerToken);
			assertThat(result.getStatus().value()).as(body).isEqualTo(400);
		}
		JsonNode tooManyErrors = json(this.returns.create(orderId, tooMany, this.customerToken)).path("errors");
		assertThat(tooManyErrors.get(0).path("field").asString()).isEqualTo("lines[0].quantity");
		assertThat(this.returns.count(orderId)).isZero();
	}

}

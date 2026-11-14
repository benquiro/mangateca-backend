package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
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
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;

/**
 * 021 US2: conteos de órdenes pendientes (PAID y PENDING_PAYMENT) y las 10 que más esperan, ordenadas por el inicio de
 * su espera (FR-015, FR-016, FR-017; SC-005).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PendingOrdersReportIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	/** Las pendientes de pago se crean dentro de su plazo de 30 minutos respecto de {@link #NOW}. */
	private static final Instant BASE = Instant.parse("2026-11-12T14:31:00Z");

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

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(NOW);
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.orders.clear();
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
	}

	@AfterEach
	void tearDown() {
		this.orders.clear();
	}

	@Test
	@DisplayName("US2-1: con una orden en cada estado y una reembolsada, solo cuentan PAID y PENDING_PAYMENT")
	void shouldCountOnlyPaidAndPendingPayment() {
		order(OrderStatus.PENDING_PAYMENT, BASE, BASE);
		order(OrderStatus.PAID, BASE.minusSeconds(3600), BASE);
		order(OrderStatus.SHIPPED, BASE.minusSeconds(3600), BASE);
		order(OrderStatus.DELIVERED, BASE.minusSeconds(3600), BASE);
		order(OrderStatus.CANCELLED, BASE, BASE);
		UUID product = UUID.randomUUID();
		this.orders.refundedOrder(UUID.randomUUID(), "ana@example.com", BASE.minusSeconds(3600), BASE,
				Map.of(product, 1), Map.of(product, 3000L));

		JsonNode report = pending();

		assertThat(report.path("paidCount").asLong()).isEqualTo(1);
		assertThat(report.path("pendingPaymentCount").asLong()).isEqualTo(1);
		assertThat(report.path("totalCount").asLong()).isEqualTo(2);
		assertThat(report.path("orders")).hasSize(2);
	}

	@Test
	@DisplayName("US2-2: de 15 pendientes se listan las 10 que más esperan, por espera ascendente y con los campos del contrato")
	void shouldListTheTenLongestWaiting() {
		List<UUID> expected = new ArrayList<>();
		for (int i = 0; i < 15; i++) {
			Instant waitingSince = BASE.plusSeconds(60L * i);
			// Las PAID se crean antes que todas las demás, pero esperan desde su pago.
			UUID id = i % 2 == 0 ? order(OrderStatus.PAID, BASE.minusSeconds(3600), waitingSince)
					: order(OrderStatus.PENDING_PAYMENT, waitingSince, waitingSince);
			if (i < 10) {
				expected.add(id);
			}
		}

		JsonNode report = pending();

		assertThat(report.path("paidCount").asLong()).isEqualTo(8);
		assertThat(report.path("pendingPaymentCount").asLong()).isEqualTo(7);
		assertThat(report.path("totalCount").asLong()).isEqualTo(15);
		JsonNode items = report.path("orders");
		assertThat(items).hasSize(10);
		for (int i = 0; i < 10; i++) {
			JsonNode item = items.get(i);
			assertThat(UUID.fromString(item.path("id").asString())).isEqualTo(expected.get(i));
			assertThat(item.path("status").asString()).isEqualTo(i % 2 == 0 ? "PAID" : "PENDING_PAYMENT");
			assertThat(item.path("total").asLong()).isEqualTo(4000);
			assertThat(item.path("totalQuantity").asInt()).isEqualTo(2);
			assertThat(item.path("waitingSince").asString()).isEqualTo(BASE.plusSeconds(60L * i).toString());
		}
	}

	@Test
	@DisplayName("US2-2: con la misma espera, el orden de desempate es el id ascendente")
	void shouldBreakTiesById() {
		List<UUID> ids = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			ids.add(order(OrderStatus.PENDING_PAYMENT, BASE, BASE));
		}
		List<String> expected = ids.stream().map(UUID::toString).sorted(Comparator.naturalOrder()).toList();

		JsonNode items = pending().path("orders");

		List<String> actual = new ArrayList<>();
		items.forEach(item -> actual.add(item.path("id").asString()));
		assertThat(actual).containsExactlyElementsOf(expected);
	}

	@Test
	@DisplayName("US2-3: sin órdenes pendientes, los conteos son 0 y la lista está vacía")
	void shouldReturnZerosWhenNothingIsPending() {
		order(OrderStatus.SHIPPED, BASE.minusSeconds(3600), BASE);

		JsonNode report = pending();

		assertThat(report.path("paidCount").asLong()).isZero();
		assertThat(report.path("pendingPaymentCount").asLong()).isZero();
		assertThat(report.path("totalCount").asLong()).isZero();
		assertThat(report.path("orders")).isEmpty();
	}

	@Test
	@DisplayName("SC-005: la consulta no modifica órdenes, líneas, historial, pagos ni reembolsos")
	void shouldNotChangeAnyData() {
		order(OrderStatus.PAID, BASE.minusSeconds(3600), BASE);
		order(OrderStatus.PENDING_PAYMENT, BASE, BASE);
		String before = this.orders.snapshotHash();

		pending();
		pending();

		assertThat(this.orders.snapshotHash()).isEqualTo(before);
	}

	// --- helpers ---

	private UUID order(OrderStatus status, Instant createdAt, Instant paidAt) {
		UUID product = UUID.randomUUID();
		return this.orders.order(UUID.randomUUID(), "ana@example.com", status, createdAt, paidAt, Map.of(product, 2),
				Map.of(product, 2000L), Map.of());
	}

	private JsonNode pending() {
		EntityExchangeResult<String> result = this.client.report("pending-orders", "", this.adminToken);
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
		return json(result);
	}

}

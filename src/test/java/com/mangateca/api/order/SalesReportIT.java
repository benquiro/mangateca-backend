package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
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
import org.springframework.http.MediaType;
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
 * 021 US1: ventas por período agrupadas por día, semana o mes, con el criterio de venta (pago vigente), la zona de la
 * tienda, el rango por defecto y los 400 de período (FR-004 a FR-009, FR-017; SC-002, SC-005).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class SalesReportIT {

	private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

	private static final String SALES_URI = "/api/v1/admin/reports/sales";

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
		this.mutableClock.set(Instant.parse("2026-11-12T15:00:00Z"));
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
	@DisplayName("US1-1: dos órdenes pagadas en días distintos, agrupadas por día, con totales y ticket promedio")
	void shouldGroupPaidOrdersByDay() {
		paid(OrderStatus.PAID, noon(2026, 11, 3), 2, 5000);
		paid(OrderStatus.PAID, noon(2026, 11, 5), 1, 5000);

		JsonNode report = sales("from=2026-11-01&to=2026-11-07&groupBy=DAY");

		assertThat(report.path("from").asString()).isEqualTo("2026-11-01");
		assertThat(report.path("to").asString()).isEqualTo("2026-11-07");
		assertThat(report.path("groupBy").asString()).isEqualTo("DAY");
		JsonNode intervals = report.path("intervals");
		assertThat(intervals).hasSize(7);
		assertInterval(intervals.get(0), "2026-11-01", "2026-11-01", 0, 0, 0);
		assertInterval(intervals.get(2), "2026-11-03", "2026-11-03", 10000, 1, 2);
		assertInterval(intervals.get(4), "2026-11-05", "2026-11-05", 5000, 1, 1);
		assertInterval(intervals.get(6), "2026-11-07", "2026-11-07", 0, 0, 0);
		JsonNode totals = report.path("totals");
		assertThat(totals.path("amount").asLong()).isEqualTo(15000);
		assertThat(totals.path("orders").asLong()).isEqualTo(2);
		assertThat(totals.path("units").asLong()).isEqualTo(3);
		assertThat(totals.path("averageTicket").asLong()).isEqualTo(7500);
	}

	@Test
	@DisplayName("029 FR-008: el reporte de ventas y ticket promedio suman solo productos y excluyen el envío")
	void shouldExcludeShippingCostFromSalesTotalsAndAverageTicket() {
		UUID p1 = UUID.randomUUID();
		UUID p2 = UUID.randomUUID();
		Instant day = noon(2026, 11, 3);
		this.orders.order(UUID.randomUUID(), "ana@example.com", OrderStatus.PAID, day.minusSeconds(300), day,
				Map.of(p1, 2), Map.of(p1, 5000L), Map.of(), 3990L);
		this.orders.order(UUID.randomUUID(), "ana@example.com", OrderStatus.DELIVERED, day.minusSeconds(300), day,
				Map.of(p2, 1), Map.of(p2, 10000L), Map.of(), 3990L);

		JsonNode report = sales("from=2026-11-01&to=2026-11-07&groupBy=DAY");

		assertInterval(report.path("intervals").get(2), "2026-11-03", "2026-11-03", 20000, 2, 3);
		JsonNode totals = report.path("totals");
		assertThat(totals.path("amount").asLong()).isEqualTo(20000);
		assertThat(totals.path("orders").asLong()).isEqualTo(2);
		assertThat(totals.path("units").asLong()).isEqualTo(3);
		assertThat(totals.path("averageTicket").asLong()).isEqualTo(10000);
	}

	@Test
	@DisplayName("US1-2: la orden creada el 31/10 y pagada a las 00:30 del 01/11 (Santiago) cuenta en noviembre y no en octubre")
	void shouldDateTheSaleByThePaymentInstant() {
		UUID product = UUID.randomUUID();
		this.orders.order(UUID.randomUUID(), "ana@example.com", OrderStatus.PAID, Instant.parse("2026-11-01T02:00:00Z"),
				Instant.parse("2026-11-01T03:30:00Z"), Map.of(product, 1), Map.of(product, 8000L), Map.of());

		JsonNode november = sales("from=2026-11-01&to=2026-11-30&groupBy=MONTH");
		JsonNode october = sales("from=2026-10-01&to=2026-10-31");

		assertThat(november.path("totals").path("orders").asLong()).isEqualTo(1);
		assertThat(november.path("totals").path("amount").asLong()).isEqualTo(8000);
		assertThat(october.path("totals").path("orders").asLong()).isZero();
	}

	@Test
	@DisplayName("US1-3: una orden pendiente de pago y una cancelada sin pago no cuentan")
	void shouldIgnoreOrdersThatWereNeverPaid() {
		paid(OrderStatus.PENDING_PAYMENT, noon(2026, 11, 3), 1, 5000);
		paid(OrderStatus.CANCELLED, noon(2026, 11, 3), 1, 5000);

		JsonNode report = sales("from=2026-11-01&to=2026-11-07");

		assertThat(report.path("totals").path("amount").asLong()).isZero();
		assertThat(report.path("totals").path("orders").asLong()).isZero();
		assertThat(report.path("totals").path("averageTicket").asLong()).isZero();
	}

	@Test
	@DisplayName("US1-4: una orden entregada cuenta una sola vez, en el día de su pago")
	void shouldCountADeliveredOrderOnceOnItsPaymentDay() {
		paid(OrderStatus.DELIVERED, noon(2026, 11, 3), 3, 1000);

		JsonNode report = sales("from=2026-11-01&to=2026-11-07");

		assertThat(report.path("totals").path("orders").asLong()).isEqualTo(1);
		assertInterval(report.path("intervals").get(2), "2026-11-03", "2026-11-03", 3000, 1, 3);
		assertInterval(report.path("intervals").get(3), "2026-11-04", "2026-11-04", 0, 0, 0);
		assertInterval(report.path("intervals").get(4), "2026-11-05", "2026-11-05", 0, 0, 0);
	}

	@Test
	@DisplayName("US1-5: una orden pagada y luego reembolsada no suma en ningún período")
	void shouldExcludeRefundedOrders() {
		UUID product = UUID.randomUUID();
		this.orders.refundedOrder(UUID.randomUUID(), "ana@example.com", noon(2026, 11, 3).minusSeconds(300),
				noon(2026, 11, 3), Map.of(product, 2), Map.of(product, 5000L));

		JsonNode wide = sales("from=2026-10-01&to=2026-11-12");
		JsonNode byDay = sales("from=2026-11-01&to=2026-11-07");
		JsonNode byMonth = sales("from=2026-10-01&to=2026-11-12&groupBy=MONTH");

		assertThat(wide.path("totals").path("orders").asLong()).isZero();
		assertThat(byDay.path("intervals").get(2).path("orders").asLong()).isZero();
		assertThat(byMonth.path("totals").path("amount").asLong()).isZero();
	}

	@Test
	@DisplayName("US1-6: sin parámetros usa los últimos 30 días agrupados por día")
	void shouldDefaultToTheLast30Days() {
		JsonNode report = sales("");

		assertThat(report.path("from").asString()).isEqualTo("2026-10-14");
		assertThat(report.path("to").asString()).isEqualTo("2026-11-12");
		assertThat(report.path("groupBy").asString()).isEqualTo("DAY");
		assertThat(report.path("intervals")).hasSize(30);
	}

	@Test
	@DisplayName("US1-7: from posterior a to, o 367 días con DAY, responden 400 invalid-report-period en from")
	void shouldRejectAnInvalidPeriod() {
		assertInvalidPeriod("from=2026-11-07&to=2026-11-01");
		assertInvalidPeriod("from=2025-11-11&to=2026-11-12");
	}

	@Test
	@DisplayName("US1-8: 730 días se aceptan por mes y por semana, pero no por día")
	void shouldAcceptLongRangesOnlyForWeekAndMonth() {
		JsonNode months = sales("from=2024-11-13&to=2026-11-12&groupBy=MONTH");

		assertThat(months.path("intervals")).hasSize(25);
		assertInterval(months.path("intervals").get(0), "2024-11-13", "2024-11-30", 0, 0, 0);
		assertInterval(months.path("intervals").get(24), "2026-11-01", "2026-11-12", 0, 0, 0);
		assertThat(sales("from=2024-11-13&to=2026-11-12&groupBy=WEEK").path("intervals")).isNotEmpty();
		assertInvalidPeriod("from=2024-11-13&to=2026-11-12&groupBy=DAY");
	}

	@Test
	@DisplayName("Bordes: un pago a medianoche de Santiago cuenta en el nuevo día; las fechas futuras devuelven días en 0")
	void shouldHandleMidnightAndFutureDays() {
		UUID product = UUID.randomUUID();
		this.orders.order(UUID.randomUUID(), "ana@example.com", OrderStatus.PAID, Instant.parse("2026-11-03T02:00:00Z"),
				Instant.parse("2026-11-03T03:00:00Z"), Map.of(product, 1), Map.of(product, 4000L), Map.of());
		this.orders.order(UUID.randomUUID(), "ana@example.com", OrderStatus.PAID, Instant.parse("2026-11-03T02:00:00Z"),
				Instant.parse("2026-11-03T02:59:59Z"), Map.of(product, 1), Map.of(product, 7000L), Map.of());

		JsonNode report = sales("from=2026-11-01&to=2026-11-07");
		JsonNode future = sales("from=2026-11-10&to=2026-11-20");

		assertInterval(report.path("intervals").get(1), "2026-11-02", "2026-11-02", 7000, 1, 1);
		assertInterval(report.path("intervals").get(2), "2026-11-03", "2026-11-03", 4000, 1, 1);
		assertThat(future.path("intervals")).hasSize(11);
		assertThat(future.path("totals").path("orders").asLong()).isZero();
	}

	@Test
	@DisplayName("SC-005: las consultas no modifican órdenes, líneas, historial, pagos ni reembolsos")
	void shouldNotChangeAnyData() {
		paid(OrderStatus.PAID, noon(2026, 11, 3), 2, 5000);
		paid(OrderStatus.SHIPPED, noon(2026, 11, 4), 1, 3000);
		UUID product = UUID.randomUUID();
		this.orders.refundedOrder(UUID.randomUUID(), "ana@example.com", noon(2026, 11, 2), noon(2026, 11, 3),
				Map.of(product, 1), Map.of(product, 2000L));
		String before = this.orders.snapshotHash();

		sales("from=2026-11-01&to=2026-11-07");
		sales("from=2026-10-01&to=2026-11-12&groupBy=MONTH");
		assertInvalidPeriod("from=2026-11-07&to=2026-11-01");

		assertThat(this.orders.snapshotHash()).isEqualTo(before);
	}

	// --- helpers ---

	private UUID paid(OrderStatus status, Instant paidAt, int quantity, long unitPrice) {
		UUID product = UUID.randomUUID();
		return this.orders.order(UUID.randomUUID(), "ana@example.com", status, paidAt.minusSeconds(300), paidAt,
				Map.of(product, quantity), Map.of(product, unitPrice), Map.of());
	}

	private JsonNode sales(String query) {
		EntityExchangeResult<String> result = this.client.report("sales", query, this.adminToken);
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
		return json(result);
	}

	private void assertInvalidPeriod(String query) {
		EntityExchangeResult<String> result = this.client.report("sales", query, this.adminToken);
		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(result.getResponseHeaders().getContentType()).isNotNull()
			.satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
		JsonNode body = json(result);
		assertThat(body.path("status").asInt()).isEqualTo(400);
		assertThat(body.path("title").asString()).isEqualTo("Bad Request");
		assertThat(body.path("instance").asString()).isEqualTo(SALES_URI);
		assertThat(body.path("type").asString()).isEqualTo("urn:mangateca:problem:invalid-report-period");
		assertThat(body.path("detail").asString()).isEqualTo("El período del informe no es válido.");
		assertThat(body.path("errors")).hasSize(1);
		assertThat(body.path("errors").get(0).path("field").asString()).isEqualTo("from");
	}

	private static void assertInterval(JsonNode interval, String start, String end, long amount, long ordersCount,
			long units) {
		assertThat(interval.path("start").asString()).isEqualTo(start);
		assertThat(interval.path("end").asString()).isEqualTo(end);
		assertThat(interval.path("amount").asLong()).isEqualTo(amount);
		assertThat(interval.path("orders").asLong()).isEqualTo(ordersCount);
		assertThat(interval.path("units").asLong()).isEqualTo(units);
	}

	private static Instant noon(int year, int month, int day) {
		return LocalDate.of(year, month, day).atTime(LocalTime.NOON).atZone(SANTIAGO).toInstant();
	}

}

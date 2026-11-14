package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;

/**
 * 021 US3: ranking de productos más vendidos del rango, con las mismas reglas de venta que US1, el título vigente del
 * catálogo y el límite de 1 a 50 (FR-005, FR-010 a FR-012; SC-002, SC-005).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class BestSellersReportIT {

	private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

	private static final String BEST_SELLERS_URI = "/api/v1/admin/reports/best-sellers";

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

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.parse("2026-11-12T15:00:00Z"));
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.orders.clear();
		this.catalog.clear();
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
	}

	@AfterEach
	void tearDown() {
		this.orders.clear();
		this.catalog.clear();
	}

	@Test
	@DisplayName("US3-1: ordena por unidades, luego monto, luego productId ascendente")
	void shouldRankByUnitsThenAmountThenProductId() {
		UUID a = catalogProduct("A");
		UUID b = catalogProduct("B");
		UUID c = catalogProduct("C");
		UUID tieOne = UUID.fromString("00000000-0000-0000-0000-00000000d001");
		UUID tieTwo = UUID.fromString("00000000-0000-0000-0000-00000000d002");
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		Map<UUID, Long> prices = new LinkedHashMap<>();
		sell(quantities, prices, a, 5, 10000);
		sell(quantities, prices, b, 8, 5000);
		sell(quantities, prices, c, 5, 12000);
		sell(quantities, prices, tieTwo, 1, 1000);
		sell(quantities, prices, tieOne, 1, 1000);
		order(OrderStatus.PAID, noon(2026, 11, 3), quantities, prices, Map.of());

		JsonNode items = bestSellers("").path("items");

		assertThat(titles(items)).startsWith("B", "C", "A");
		assertItem(items.get(0), b, "B", 8, 40000);
		assertItem(items.get(1), c, "C", 5, 60000);
		assertItem(items.get(2), a, "A", 5, 50000);
		assertThat(items.get(3).path("productId").asString()).isEqualTo(tieOne.toString());
		assertThat(items.get(4).path("productId").asString()).isEqualTo(tieTwo.toString());
	}

	@Test
	@DisplayName("US3-2: usa el título actual del catálogo y, si el producto ya no existe, el último título vendido en el rango")
	void shouldResolveTheTitle() {
		UUID current = catalogProduct("Nuevo");
		UUID gone = UUID.randomUUID();
		order(OrderStatus.PAID, noon(2026, 11, 3), Map.of(current, 1), Map.of(current, 1000L), Map.of(current, "Viejo"));
		order(OrderStatus.PAID, noon(2026, 11, 2), Map.of(gone, 1), Map.of(gone, 500L), Map.of(gone, "T1"));
		order(OrderStatus.PAID, noon(2026, 11, 4), Map.of(gone, 1), Map.of(gone, 500L), Map.of(gone, "T2"));
		order(OrderStatus.PAID, noon(2026, 11, 10), Map.of(gone, 1), Map.of(gone, 500L), Map.of(gone, "T3"));

		JsonNode items = bestSellers("from=2026-11-01&to=2026-11-05").path("items");

		assertThat(items).hasSize(2);
		assertItem(items.get(0), gone, "T2", 2, 1000);
		assertItem(items.get(1), current, "Nuevo", 1, 1000);
	}

	@Test
	@DisplayName("US3-3: el límite es 10 por defecto, admite hasta 50 y rechaza 0 y 51 con 400 en limit")
	void shouldApplyTheLimit() {
		for (int i = 0; i < 12; i++) {
			UUID product = UUID.randomUUID();
			order(OrderStatus.PAID, noon(2026, 11, 3), Map.of(product, 1), Map.of(product, 1000L + i), Map.of());
		}

		assertThat(bestSellers("").path("items")).hasSize(10);
		assertThat(bestSellers("limit=50").path("items")).hasSize(12);
		assertThat(bestSellers("limit=3").path("items")).hasSize(3);
		assertBadLimit("limit=0");
		assertBadLimit("limit=51");
	}

	@Test
	@DisplayName("US3-4: pendientes, canceladas sin pago, reembolsadas y ventas fuera del rango no cuentan; una entregada cuenta una vez")
	void shouldApplyTheSaleRules() {
		UUID counted = UUID.randomUUID();
		UUID ignored = UUID.randomUUID();
		order(OrderStatus.DELIVERED, noon(2026, 11, 3), Map.of(counted, 2), Map.of(counted, 1000L), Map.of());
		order(OrderStatus.PENDING_PAYMENT, noon(2026, 11, 3), Map.of(ignored, 1), Map.of(ignored, 9000L), Map.of());
		order(OrderStatus.CANCELLED, noon(2026, 11, 3), Map.of(ignored, 1), Map.of(ignored, 9000L), Map.of());
		order(OrderStatus.PAID, noon(2026, 9, 1), Map.of(ignored, 1), Map.of(ignored, 9000L), Map.of());
		this.orders.refundedOrder(UUID.randomUUID(), "ana@example.com", noon(2026, 11, 2), noon(2026, 11, 3),
				Map.of(ignored, 1), Map.of(ignored, 9000L));

		JsonNode items = bestSellers("").path("items");

		assertThat(items).hasSize(1);
		assertItem(items.get(0), counted, "Producto 1", 2, 2000);
	}

	@Test
	@DisplayName("Bordes: rango por defecto, período sin ventas, 400 invalid-report-period y máximo de 1.096 días")
	void shouldHandleEdgeCases() {
		JsonNode empty = bestSellers("");

		assertThat(empty.path("from").asString()).isEqualTo("2026-10-14");
		assertThat(empty.path("to").asString()).isEqualTo("2026-11-12");
		assertThat(empty.path("items")).isEmpty();
		assertInvalidPeriod("from=2026-11-07&to=2026-11-01");
		assertInvalidPeriod("from=2023-11-12&to=2026-11-12");
		assertThat(bestSellers("from=2023-11-13&to=2026-11-12").path("items")).isEmpty();
	}

	@Test
	@DisplayName("SC-005: la consulta no modifica órdenes, líneas, historial, pagos ni reembolsos")
	void shouldNotChangeAnyData() {
		UUID product = UUID.randomUUID();
		order(OrderStatus.PAID, noon(2026, 11, 3), Map.of(product, 2), Map.of(product, 1000L), Map.of());
		String before = this.orders.snapshotHash();

		bestSellers("");
		bestSellers("limit=50");

		assertThat(this.orders.snapshotHash()).isEqualTo(before);
	}

	// --- helpers ---

	private UUID catalogProduct(String title) {
		UUID publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		return this.catalog.product(title, publisher).status(PublicationStatus.PUBLISHED).price(1000).insert();
	}

	private static void sell(Map<UUID, Integer> quantities, Map<UUID, Long> prices, UUID product, int quantity,
			long unitPrice) {
		quantities.put(product, quantity);
		prices.put(product, unitPrice);
	}

	private UUID order(OrderStatus status, Instant paidAt, Map<UUID, Integer> quantities, Map<UUID, Long> prices,
			Map<UUID, String> titles) {
		return this.orders.order(UUID.randomUUID(), "ana@example.com", status, paidAt.minusSeconds(300), paidAt,
				quantities, prices, titles);
	}

	private JsonNode bestSellers(String query) {
		EntityExchangeResult<String> result = this.client.report("best-sellers", query, this.adminToken);
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
		return json(result);
	}

	private void assertBadLimit(String query) {
		EntityExchangeResult<String> result = this.client.report("best-sellers", query, this.adminToken);
		assertThat(result.getStatus().value()).isEqualTo(400);
		JsonNode errors = json(result).path("errors");
		assertThat(errors).hasSize(1);
		assertThat(errors.get(0).path("field").asString()).isEqualTo("limit");
	}

	private void assertInvalidPeriod(String query) {
		EntityExchangeResult<String> result = this.client.report("best-sellers", query, this.adminToken);
		assertThat(result.getStatus().value()).isEqualTo(400);
		JsonNode body = json(result);
		assertThat(body.path("type").asString()).isEqualTo("urn:mangateca:problem:invalid-report-period");
		assertThat(body.path("instance").asString()).isEqualTo(BEST_SELLERS_URI);
		assertThat(body.path("errors").get(0).path("field").asString()).isEqualTo("from");
	}

	private static void assertItem(JsonNode item, UUID productId, String title, long units, long amount) {
		assertThat(item.path("productId").asString()).isEqualTo(productId.toString());
		assertThat(item.path("title").asString()).isEqualTo(title);
		assertThat(item.path("units").asLong()).isEqualTo(units);
		assertThat(item.path("amount").asLong()).isEqualTo(amount);
	}

	private static List<String> titles(JsonNode items) {
		List<String> titles = new ArrayList<>();
		items.forEach(item -> titles.add(item.path("title").asString()));
		return titles;
	}

	private static Instant noon(int year, int month, int day) {
		return LocalDate.of(year, month, day).atTime(LocalTime.NOON).atZone(SANTIAGO).toInstant();
	}

}

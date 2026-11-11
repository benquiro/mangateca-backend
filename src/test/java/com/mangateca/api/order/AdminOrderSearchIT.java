package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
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

/**
 * 008 US2: el listado administrativo filtra por varios estados, correo del cliente y periodo en America/Santiago,
 * combinables, con el total de coincidencias (FR-007, FR-009, FR-010).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderSearchIT {

	private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

	private static final String ANA = "ana@example.com";

	private static final String BEN = "ben@example.com";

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

	private UUID product;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		this.orders.clear();
		new CartTestData(this.jdbc).clear();
		catalog.clear();
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
		this.product = CartTestData.publishedProduct(catalog, new InventoryTestData(this.jdbc), "P " + UUID.randomUUID(),
				1000, 10);
	}

	@Test
	@DisplayName("US2 escenario «Filtrar por varios estados»: solo PAID y SHIPPED, de la más reciente a la más antigua")
	void shouldFilterBySeveralStatuses() {
		UUID paid = order(ANA, OrderStatus.PAID, noon(2026, 11, 1));
		order(BEN, OrderStatus.PENDING_PAYMENT, noon(2026, 11, 2));
		UUID shipped = order(BEN, OrderStatus.SHIPPED, noon(2026, 11, 3));
		order(ANA, OrderStatus.CANCELLED, noon(2026, 11, 4));

		JsonNode page = list("status=PAID&status=SHIPPED");

		assertThat(ids(page)).containsExactly(shipped, paid);
		assertThat(totalElements(page)).isEqualTo(2);
	}

	@Test
	@DisplayName("US2 escenario «Filtrar por correo del cliente»: customer=ANA@example devuelve las 2 de ana@example.com")
	void shouldFilterByCustomerEmail() {
		UUID first = order(ANA, OrderStatus.PAID, noon(2026, 11, 1));
		order(BEN, OrderStatus.PAID, noon(2026, 11, 2));
		UUID second = order(ANA, OrderStatus.SHIPPED, noon(2026, 11, 3));

		assertThat(ids(list("customer=ANA@example"))).containsExactly(second, first);
	}

	@Test
	@DisplayName("US2 escenario «Filtrar por periodo de creación»: from=2026-11-02&to=2026-11-05 → solo la del 2026-11-05")
	void shouldFilterByPeriod() {
		order(ANA, OrderStatus.PAID, noon(2026, 11, 1));
		UUID inside = order(ANA, OrderStatus.PAID, noon(2026, 11, 5));
		order(ANA, OrderStatus.PAID, noon(2026, 11, 10));

		assertThat(ids(list("from=2026-11-02&to=2026-11-05"))).containsExactly(inside);
	}

	@Test
	@DisplayName("US2 escenario «Combinar filtros»: estado, cliente y periodo a la vez → solo la PAID de ana")
	void shouldCombineFilters() {
		UUID match = order(ANA, OrderStatus.PAID, noon(2026, 11, 5));
		order(ANA, OrderStatus.SHIPPED, noon(2026, 11, 5));
		order(BEN, OrderStatus.PAID, noon(2026, 11, 5));
		order(ANA, OrderStatus.PAID, noon(2026, 11, 6));

		assertThat(ids(list("status=PAID&customer=ana@&from=2026-11-05&to=2026-11-05"))).containsExactly(match);
	}

	@Test
	@DisplayName("US2 escenario «Sin resultados»: página vacía con totalElements = 0")
	void shouldReturnEmptyPage() {
		order(ANA, OrderStatus.PAID, noon(2026, 11, 5));

		JsonNode page = list("customer=nadie");

		assertThat(page.path("content")).isEmpty();
		assertThat(totalElements(page)).isZero();
	}

	// --- casos borde ---

	@Test
	@DisplayName("Edge Cases: status vacío se ignora y un estado repetido cuenta una vez")
	void shouldIgnoreEmptyAndRepeatedStatuses() {
		UUID paid = order(ANA, OrderStatus.PAID, noon(2026, 11, 1));
		UUID shipped = order(ANA, OrderStatus.SHIPPED, noon(2026, 11, 2));

		assertThat(ids(list("status="))).containsExactly(shipped, paid);
		assertThat(ids(list("status=PAID&status=PAID"))).containsExactly(paid);
	}

	@Test
	@DisplayName("Edge Cases: la orden de las 23:59:59 del día to se incluye y la de las 00:00 del día siguiente no")
	void shouldIncludeWholeLastDay() {
		LocalDate to = LocalDate.of(2026, 11, 5);
		UUID lastSecond = order(ANA, OrderStatus.PAID, to.atTime(23, 59, 59).atZone(SANTIAGO).toInstant());
		order(ANA, OrderStatus.PAID, to.plusDays(1).atStartOfDay(SANTIAGO).toInstant());

		assertThat(ids(list("from=2026-11-05&to=2026-11-05"))).containsExactly(lastSecond);
	}

	@Test
	@DisplayName("Edge Cases: % y _ en customer se buscan literalmente")
	void shouldSearchWildcardsLiterally() {
		UUID literal = order("a_b%c@example.com", OrderStatus.PAID, noon(2026, 11, 1));
		order("axbyc@example.com", OrderStatus.PAID, noon(2026, 11, 2));

		assertThat(ids(list("customer=a_b%c"))).containsExactly(literal);
		assertThat(ids(list("customer=%"))).containsExactly(literal);
	}

	@Test
	@DisplayName("FR-009: totalElements es el total filtrado aunque la página tenga size=1")
	void shouldReportFilteredTotal() {
		order(ANA, OrderStatus.PAID, noon(2026, 11, 1));
		order(ANA, OrderStatus.PAID, noon(2026, 11, 2));
		order(ANA, OrderStatus.PAID, noon(2026, 11, 3));
		order(BEN, OrderStatus.PAID, noon(2026, 11, 4));

		JsonNode page = list("customer=ana&size=1");

		assertThat(page.path("content")).hasSize(1);
		assertThat(totalElements(page)).isEqualTo(3);
	}

	// --- helpers ---

	private UUID order(String email, OrderStatus status, Instant createdAt) {
		return this.orders.order(UUID.randomUUID(), email, status, createdAt, Map.of(this.product, 1),
				Map.of(this.product, 1000L));
	}

	private JsonNode list(String query) {
		EntityExchangeResult<String> result = this.client.adminList(query, this.adminToken);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return json(result);
	}

	private static Instant noon(int year, int month, int day) {
		return LocalDate.of(year, month, day).atTime(LocalTime.NOON).atZone(SANTIAGO).toInstant();
	}

	private static long totalElements(JsonNode page) {
		return page.path("page").path("totalElements").asLong();
	}

	private static List<UUID> ids(JsonNode page) {
		List<UUID> ids = new ArrayList<>();
		for (JsonNode item : page.path("content")) {
			ids.add(UUID.fromString(item.path("id").asString()));
		}
		return ids;
	}

}

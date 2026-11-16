package com.mangateca.api.catalog.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.ProductSalesRefreshService;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.platform.SharedGenerations;
import com.mangateca.api.platform.SharedGenerations.Region;

/** US1 / R2: el trabajo horario (vía su servicio) recalcula las ventas de 30 días y sube la generación {@code SALES}. */
@Import({ TestcontainersConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest
class ProductSalesRefreshJobIT {

	private static final Instant NOW = Instant.parse("2026-11-15T12:00:00Z");

	private static final UUID CUSTOMER = UUID.randomUUID();

	/** El trabajo solo delega en el servicio; llamarlo evita el bloqueo mínimo de ShedLock entre ejecuciones. */
	@Autowired
	private ProductSalesRefreshService service;

	@Autowired
	private MutableClock clock;

	@Autowired
	private SharedGenerations generations;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private OrderTestData orders;

	private UUID recent;

	private UUID old;

	private UUID cancelled;

	private UUID pending;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.catalog = new CatalogTestData(this.jdbc);
		this.orders = new OrderTestData(this.jdbc);
		clearAll();
		UUID publisher = this.catalog.publisher("Editorial");
		this.recent = published("Reciente", publisher);
		this.old = published("Antiguo", publisher);
		this.cancelled = published("Cancelado", publisher);
		this.pending = published("Pendiente", publisher);
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.orders.clear();
		this.catalog.clear();
	}

	private UUID published(String title, UUID publisher) {
		return this.catalog.product(title, publisher).status(PublicationStatus.PUBLISHED).insert();
	}

	private void order(OrderStatus status, Instant paidAt, UUID product, int units) {
		this.orders.order(CUSTOMER, "ana@example.com", status, paidAt.minus(Duration.ofMinutes(5)), paidAt,
				Map.of(product, units), Map.of(product, 1000L), Map.of());
	}

	@Test
	@DisplayName("Escenario 2: ventas de hace 40 días no cuentan; canceladas y pendientes tampoco")
	void shouldCountOnlyPaidOrdersOfTheLast30Days() {
		order(OrderStatus.DELIVERED, NOW.minus(Duration.ofDays(2)), this.recent, 7);
		order(OrderStatus.PAID, NOW.minus(Duration.ofDays(10)), this.recent, 3);
		order(OrderStatus.DELIVERED, NOW.minus(Duration.ofDays(40)), this.old, 10);
		order(OrderStatus.CANCELLED, NOW.minus(Duration.ofDays(1)), this.cancelled, 9);
		order(OrderStatus.PENDING_PAYMENT, NOW.minus(Duration.ofDays(1)), this.pending, 4);

		this.service.refresh();

		assertThat(units(this.recent)).isEqualTo(10);
		assertThat(units(this.old)).isZero();
		assertThat(units(this.cancelled)).isZero();
		assertThat(units(this.pending)).isZero();
	}

	@Test
	@DisplayName("Una segunda ejecución pone 0 a lo que salió de la ventana y sube la generación SALES")
	void shouldZeroProductsThatLeftTheWindowAndBumpGeneration() {
		order(OrderStatus.DELIVERED, NOW.minus(Duration.ofDays(2)), this.recent, 7);
		this.service.refresh();
		assertThat(units(this.recent)).isEqualTo(7);
		long before = this.generations.current(Region.SALES);

		this.clock.set(NOW.plus(Duration.ofDays(31)));
		this.service.refresh();

		assertThat(units(this.recent)).isZero();
		assertThat(this.generations.current(Region.SALES)).isGreaterThan(before);
	}

	private int units(UUID product) {
		return this.jdbc.sql("SELECT units_sold_30d FROM product_metrics WHERE product_id = :id")
			.param("id", product)
			.query(Integer.class)
			.optional()
			.orElse(0);
	}

}

package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.application.StockAdjustmentCommand;
import com.mangateca.api.inventory.application.StockAdjustmentService;
import com.mangateca.api.inventory.application.StockLevelCreator;
import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.AdminRef;
import com.mangateca.api.inventory.support.InventoryTestData;

/** R1 / FR-005: toda variación de stock deja {@code product_metrics.in_stock = (quantity > 0)} en la misma transacción. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InventoryProductMetricsIT {

	private static final AdminRef ADMIN = new AdminRef(UUID.randomUUID(), "admin@example.com");

	@Autowired
	private StockAdjustmentService adjustments;

	@Autowired
	private InventoryReservations reservations;

	@Autowired
	private StockLevelCreator creator;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.catalog.clear();
		this.product = this.catalog.product("Berserk 1", this.catalog.publisher("Editorial"))
			.status(PublicationStatus.PUBLISHED)
			.insert();
	}

	@AfterEach
	void tearDown() {
		this.catalog.clear();
	}

	@Test
	@DisplayName("R1: un stock nuevo crea la métrica en false y un ajuste la pasa a true y de vuelta a false")
	@WithMockUser(roles = "ADMIN")
	void shouldFollowStockAdjustments() {
		this.creator.createIfAbsent(this.product, java.time.Instant.parse("2026-11-15T10:00:00Z"));
		assertThat(inStock()).isFalse();

		this.adjustments.adjust(new StockAdjustmentCommand(this.product, 5, AdjustmentReason.RESTOCK, null, 0, ADMIN));
		assertThat(inStock()).isTrue();

		this.adjustments.adjust(new StockAdjustmentCommand(this.product, -5, AdjustmentReason.LOSS, null, 1, ADMIN));
		assertThat(inStock()).isFalse();
	}

	@Test
	@DisplayName("R1: reservar todo el stock pone false y liberarlo pone true")
	void shouldFollowReservationAndRelease() {
		this.inventory.stock(this.product, 2, 0);
		UUID orderId = UUID.randomUUID();

		this.tx.executeWithoutResult(s -> this.reservations.reserve(orderId, Map.of(this.product, 2)));
		assertThat(inStock()).isFalse();

		this.tx.executeWithoutResult(s -> this.reservations.release(orderId, Map.of(this.product, 2)));
		assertThat(inStock()).isTrue();
	}

	@Test
	@DisplayName("R1: si la transacción se revierte, la métrica no cambia")
	void shouldRollBackMetricWithTransaction() {
		this.inventory.stock(this.product, 2, 0);
		this.tx.executeWithoutResult(s -> this.reservations.release(UUID.randomUUID(), Map.of(this.product, 1)));
		assertThat(inStock()).isTrue();

		assertThatThrownBy(() -> this.tx.executeWithoutResult(s -> {
			this.reservations.reserve(UUID.randomUUID(), Map.of(this.product, 2));
			throw new IllegalStateException("rollback");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(inStock()).isTrue();
	}

	private boolean inStock() {
		return this.jdbc.sql("SELECT in_stock FROM product_metrics WHERE product_id = :id")
			.param("id", this.product)
			.query(Boolean.class)
			.single();
	}

}

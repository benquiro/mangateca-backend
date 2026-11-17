package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;

/** R1: cada escritor de la proyección {@code product_metrics} actualiza solo su columna. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ProductMetricsIT {

	private static final Instant REFRESHED = Instant.parse("2026-11-15T10:00:00Z");

	@Autowired
	private ProductMetrics metrics;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.catalog = new CatalogTestData(this.jdbc);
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
	@DisplayName("R1: cada escritor crea la fila si no existe y actualiza solo su columna")
	void shouldUpdateOnlyOwnColumn() {
		this.tx.executeWithoutResult(s -> this.metrics.updateInStock(this.product, true));
		assertThat(row()).containsEntry("in_stock", true)
			.containsEntry("units_sold_30d", 0)
			.containsEntry("rating_count", 0)
			.containsEntry("rating_sum", 0);

		this.tx.executeWithoutResult(s -> this.metrics.updateRating(this.product, 3, 13));
		assertThat(row()).containsEntry("in_stock", true)
			.containsEntry("rating_count", 3)
			.containsEntry("rating_sum", 13)
			.containsEntry("units_sold_30d", 0);

		this.tx.executeWithoutResult(s -> this.metrics.replaceUnitsSold(Map.of(this.product, 7L), REFRESHED));
		assertThat(row()).containsEntry("in_stock", true)
			.containsEntry("rating_count", 3)
			.containsEntry("rating_sum", 13)
			.containsEntry("units_sold_30d", 7);

		this.tx.executeWithoutResult(s -> this.metrics.updateInStock(this.product, false));
		assertThat(row()).containsEntry("in_stock", false)
			.containsEntry("rating_count", 3)
			.containsEntry("units_sold_30d", 7);
	}

	@Test
	@DisplayName("R1: replaceUnitsSold pone 0 a lo que no viene en el mapa")
	void shouldZeroProductsOutsideTheWindow() {
		UUID other = this.catalog.product("Berserk 2", this.catalog.publisher("Otra")).insert();
		this.tx.executeWithoutResult(s -> this.metrics.replaceUnitsSold(Map.of(this.product, 5L, other, 2L), REFRESHED));

		this.tx.executeWithoutResult(s -> this.metrics.replaceUnitsSold(Map.of(this.product, 1L), REFRESHED));

		assertThat(units(this.product)).isEqualTo(1);
		assertThat(units(other)).isZero();
		this.tx.executeWithoutResult(s -> this.metrics.replaceUnitsSold(Map.of(), REFRESHED));
		assertThat(units(this.product)).isZero();
	}

	@Test
	@DisplayName("R1: la base rechaza rating_sum > 5 * rating_count")
	void shouldRejectInconsistentRatingSumInDatabase() {
		assertThatThrownBy(() -> this.jdbc
			.sql("INSERT INTO product_metrics (product_id, rating_count, rating_sum) VALUES (:id, 1, 6)")
			.param("id", this.product)
			.update()).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("R1: la fachada rechaza un agregado imposible antes de llegar a la base")
	void shouldRejectInconsistentRatingSumInFacade() {
		assertThatThrownBy(() -> this.tx.executeWithoutResult(s -> this.metrics.updateRating(this.product, 1, 6)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("035 S3 (#7): updateStock persiste stock_quantity e in_stock en product_metrics")
	void shouldPersistStockQuantityAndInStock() {
		this.tx.executeWithoutResult(s -> this.metrics.updateStock(this.product, 14));
		assertThat(row()).containsEntry("in_stock", true).containsEntry("stock_quantity", 14);

		this.tx.executeWithoutResult(s -> this.metrics.updateStock(this.product, 0));
		assertThat(row()).containsEntry("in_stock", false).containsEntry("stock_quantity", 0);
	}

	private Map<String, Object> row() {
		return this.jdbc.sql("SELECT * FROM product_metrics WHERE product_id = :id")
			.param("id", this.product)
			.query()
			.singleRow();
	}

	private int units(UUID id) {
		return this.jdbc.sql("SELECT units_sold_30d FROM product_metrics WHERE product_id = :id")
			.param("id", id)
			.query(Integer.class)
			.single();
	}

}

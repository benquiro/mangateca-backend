package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Proyección {@link ProductMetric}. Tres escritores, cada uno con su propia columna: el {@code ON CONFLICT} solo
 * actualiza esa columna, así que ninguno pisa a los otros y la fila se crea si no existe (research R1).
 */
public interface ProductMetricRepository extends JpaRepository<ProductMetric, UUID> {

	/** Métricas de los productos de una página, en una sola consulta. */
	List<ProductMetric> findAllByProductIdIn(Collection<UUID> productIds);

	@Modifying
	@Query(value = """
			INSERT INTO product_metrics (product_id, in_stock) VALUES (:productId, :inStock)
			ON CONFLICT (product_id) DO UPDATE SET in_stock = EXCLUDED.in_stock""", nativeQuery = true)
	void upsertInStock(@Param("productId") UUID productId, @Param("inStock") boolean inStock);

	@Modifying
	@Query(value = """
			INSERT INTO product_metrics (product_id, in_stock, stock_quantity)
			VALUES (:productId, :inStock, :stockQuantity)
			ON CONFLICT (product_id) DO UPDATE SET in_stock = EXCLUDED.in_stock,
			stock_quantity = EXCLUDED.stock_quantity""", nativeQuery = true)
	void upsertStock(@Param("productId") UUID productId, @Param("inStock") boolean inStock,
			@Param("stockQuantity") int stockQuantity);

	@Modifying
	@Query(value = """
			INSERT INTO product_metrics (product_id, rating_count, rating_sum) VALUES (:productId, :count, :sum)
			ON CONFLICT (product_id) DO UPDATE SET rating_count = EXCLUDED.rating_count,
			rating_sum = EXCLUDED.rating_sum""", nativeQuery = true)
	void upsertRating(@Param("productId") UUID productId, @Param("count") int count, @Param("sum") int sum);

	@Modifying
	@Query(value = """
			INSERT INTO product_metrics (product_id, units_sold_30d, sales_refreshed_at)
			VALUES (:productId, :units, :refreshedAt)
			ON CONFLICT (product_id) DO UPDATE SET units_sold_30d = EXCLUDED.units_sold_30d,
			sales_refreshed_at = EXCLUDED.sales_refreshed_at""", nativeQuery = true)
	void upsertUnitsSold(@Param("productId") UUID productId, @Param("units") int units,
			@Param("refreshedAt") Instant refreshedAt);

	/** Pone a 0 las ventas de todo producto que no está entre {@code keep} (salió de la ventana). */
	@Modifying
	@Query(value = """
			UPDATE product_metrics SET units_sold_30d = 0, sales_refreshed_at = :refreshedAt
			WHERE product_id NOT IN (:keep)""", nativeQuery = true)
	void resetUnitsSoldExcept(@Param("keep") Collection<UUID> keep, @Param("refreshedAt") Instant refreshedAt);

	@Modifying
	@Query(value = "UPDATE product_metrics SET units_sold_30d = 0, sales_refreshed_at = :refreshedAt",
			nativeQuery = true)
	void resetAllUnitsSold(@Param("refreshedAt") Instant refreshedAt);

}

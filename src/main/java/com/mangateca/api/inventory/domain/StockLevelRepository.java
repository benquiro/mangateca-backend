package com.mangateca.api.inventory.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockLevelRepository extends JpaRepository<StockLevel, UUID> {

	/**
	 * Crea la fila de stock con cantidad 0 si no existe; idempotente. Sin {@code @Transactional}: lo invoca la capa de
	 * aplicación en su propia transacción.
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO stock_levels (product_id, quantity, version, updated_at)
			VALUES (:productId, 0, 0, :at)
			ON CONFLICT (product_id) DO NOTHING""")
	int insertIfAbsent(@Param("productId") UUID productId, @Param("at") Instant at);

	/**
	 * Stocks de los productos dados bloqueados para escritura ({@code FOR UPDATE}) en orden fijo de {@code productId},
	 * para que dos reservas concurrentes no se bloqueen mutuamente (research R5). Los productos sin fila no aparecen.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from StockLevel s where s.productId in :ids order by s.productId")
	List<StockLevel> findAllForUpdate(@Param("ids") Collection<UUID> ids);

	/**
	 * Página de stocks ordenada por {@code (quantity, product_id)}. Los IDs viajan como un solo literal de arreglo
	 * convertido a {@code uuid[]}: sin el límite de parámetros de un {@code IN}. El CTE {@code MATERIALIZED} evalúa esa
	 * conversión una sola vez: sin él, según las estadísticas de la tabla, PostgreSQL la repite por cada fila y el
	 * costo se vuelve cuadrático (minutos con 70.000 productos). Usar {@link #findPage}.
	 */
	@Query(nativeQuery = true, value = """
			WITH ids AS MATERIALIZED (SELECT CAST(:productIds AS uuid[]) AS ids)
			SELECT s.* FROM stock_levels s CROSS JOIN ids
			WHERE s.quantity <= :maxQuantity AND (:allProducts OR s.product_id = ANY (ids.ids))
			ORDER BY s.quantity, s.product_id""", countQuery = """
			WITH ids AS MATERIALIZED (SELECT CAST(:productIds AS uuid[]) AS ids)
			SELECT count(*) FROM stock_levels s CROSS JOIN ids
			WHERE s.quantity <= :maxQuantity AND (:allProducts OR s.product_id = ANY (ids.ids))""")
	Page<StockLevel> findPageNative(@Param("maxQuantity") int maxQuantity, @Param("allProducts") boolean allProducts,
			@Param("productIds") String productIds, Pageable pageable);

	/**
	 * Página de stocks con filtros opcionales: {@code maxQuantity} nulo no limita la cantidad y {@code productIds}
	 * nulo no limita los productos. El {@code Pageable} no debe llevar {@code Sort}: el orden es fijo.
	 */
	default Page<StockLevel> findPage(@Nullable Integer maxQuantity, @Nullable Set<UUID> productIds,
			Pageable pageable) {
		String literal = productIds == null ? "{}" : arrayLiteral(productIds);
		return findPageNative(maxQuantity == null ? Integer.MAX_VALUE : maxQuantity, productIds == null, literal,
				pageable);
	}

	/** Cantidad de stocks con el mismo {@code WHERE} y el mismo CTE que {@link #findPageNative}. Usar {@link #count}. */
	@Query(nativeQuery = true, value = """
			WITH ids AS MATERIALIZED (SELECT CAST(:productIds AS uuid[]) AS ids)
			SELECT count(*) FROM stock_levels s CROSS JOIN ids
			WHERE s.quantity <= :maxQuantity AND (:allProducts OR s.product_id = ANY (ids.ids))""")
	long countNative(@Param("maxQuantity") int maxQuantity, @Param("allProducts") boolean allProducts,
			@Param("productIds") String productIds);

	/**
	 * Cantidad de stocks con los mismos filtros opcionales que {@link #findPage}: {@code maxQuantity} nulo no limita
	 * la cantidad y {@code productIds} nulo no limita los productos.
	 */
	default long count(@Nullable Integer maxQuantity, @Nullable Set<UUID> productIds) {
		String literal = productIds == null ? "{}" : arrayLiteral(productIds);
		return countNative(maxQuantity == null ? Integer.MAX_VALUE : maxQuantity, productIds == null, literal);
	}

	/** Suma de unidades de los productos dados, con el mismo literal de arreglo que {@link #findPageNative}. */
	@Query(nativeQuery = true, value = """
			WITH ids AS MATERIALIZED (SELECT CAST(:productIds AS uuid[]) AS ids)
			SELECT coalesce(sum(s.quantity), 0) FROM stock_levels s CROSS JOIN ids
			WHERE s.product_id = ANY (ids.ids)""")
	long sumQuantityNative(@Param("productIds") String productIds);

	/** Unidades en stock de los productos dados; los productos sin fila no suman. */
	default long sumQuantity(Set<UUID> productIds) {
		return productIds.isEmpty() ? 0 : sumQuantityNative(arrayLiteral(productIds));
	}

	private static String arrayLiteral(Set<UUID> ids) {
		StringBuilder literal = new StringBuilder("{");
		boolean first = true;
		for (UUID id : ids) {
			if (!first) {
				literal.append(',');
			}
			literal.append(id);
			first = false;
		}
		return literal.append('}').toString();
	}

}

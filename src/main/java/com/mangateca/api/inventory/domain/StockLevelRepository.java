package com.mangateca.api.inventory.domain;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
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
	 * Página de stocks ordenada por {@code (quantity, product_id)}. Los IDs viajan como un solo literal de arreglo
	 * convertido a {@code uuid[]}: sin el límite de parámetros de un {@code IN}. Usar {@link #findPage}.
	 */
	@Query(nativeQuery = true, value = """
			SELECT * FROM stock_levels
			WHERE quantity <= :maxQuantity AND (:allProducts OR product_id = ANY (CAST(:productIds AS uuid[])))
			ORDER BY quantity, product_id""", countQuery = """
			SELECT count(*) FROM stock_levels
			WHERE quantity <= :maxQuantity AND (:allProducts OR product_id = ANY (CAST(:productIds AS uuid[])))""")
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

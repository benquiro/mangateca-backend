package com.mangateca.api.inventory.domain;

import java.time.Instant;
import java.util.UUID;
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

}

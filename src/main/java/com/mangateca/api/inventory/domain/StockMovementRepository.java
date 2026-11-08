package com.mangateca.api.inventory.domain;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

	/** Historial del producto, del más reciente al más antiguo (orden fijo por la versión de stock). */
	Page<StockMovement> findByProductIdOrderByStockVersionDesc(UUID productId, Pageable pageable);

}

package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.ProductMetrics;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crea la fila de stock en una transacción propia: si la FK hacia {@code products} falla (borrador ya eliminado), solo
 * se revierte esta transacción y la del llamador sigue sana (research R3).
 */
@Component
public class StockLevelCreator {

	private final StockLevelRepository stockLevels;

	private final ProductMetrics productMetrics;

	public StockLevelCreator(StockLevelRepository stockLevels, ProductMetrics productMetrics) {
		this.stockLevels = stockLevels;
		this.productMetrics = productMetrics;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createIfAbsent(UUID productId, Instant at) {
		// Solo la fila nueva (cantidad 0) fija la métrica: una fila preexistente conserva la suya.
		if (stockLevels.insertIfAbsent(productId, at) == 1) {
			productMetrics.updateInStock(productId, false);
		}
	}

}

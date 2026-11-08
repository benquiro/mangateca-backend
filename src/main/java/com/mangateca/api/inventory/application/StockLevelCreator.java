package com.mangateca.api.inventory.application;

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

	public StockLevelCreator(StockLevelRepository stockLevels) {
		this.stockLevels = stockLevels;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createIfAbsent(UUID productId, Instant at) {
		stockLevels.insertIfAbsent(productId, at);
	}

}

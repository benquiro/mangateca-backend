package com.mangateca.api.inventory;

import com.mangateca.api.catalog.ProductMetrics;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import com.mangateca.api.inventory.domain.StockMovement;
import com.mangateca.api.inventory.domain.StockMovementRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code inventory}, consumida por {@code order}: reposición del stock de una devolución ya
 * reembolsada (feature 034, FR-026a). Corre siempre dentro de la transacción de quien la llama ({@code MANDATORY}),
 * bloquea las filas de stock en orden fijo de producto y actualiza {@code product_metrics.in_stock} en la misma
 * transacción, igual que {@link InventoryReservations}.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class InventoryReturns {

	private final StockLevelRepository stockLevelRepository;

	private final StockMovementRepository stockMovementRepository;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final ProductMetrics productMetrics;

	public InventoryReturns(StockLevelRepository stockLevelRepository, StockMovementRepository stockMovementRepository,
			Clock clock, ApplicationEventPublisher events, ProductMetrics productMetrics) {
		this.stockLevelRepository = stockLevelRepository;
		this.stockMovementRepository = stockMovementRepository;
		this.clock = clock;
		this.events = events;
		this.productMetrics = productMetrics;
	}

	/**
	 * Suma las cantidades devueltas por producto y registra un movimiento {@code RETURN} con el id de la orden por cada
	 * una, aunque el producto ya no esté publicado. Una fila de stock ausente es inalcanzable (research R8) →
	 * {@link IllegalStateException}.
	 */
	public void restock(UUID orderId, Map<UUID, Integer> quantities) {
		if (quantities.isEmpty()) {
			return;
		}
		List<StockLevel> levels = stockLevelRepository.findAllForUpdate(quantities.keySet());
		if (levels.size() != quantities.size()) {
			throw new IllegalStateException("falta la fila de stock de un producto devuelto");
		}
		List<StockMovement> movements = new ArrayList<>(levels.size());
		for (StockLevel level : levels) {
			movements.add(level.restock(quantities.get(level.getProductId()), orderId, clock));
		}
		stockMovementRepository.saveAll(movements);
		levels.forEach(level -> productMetrics.updateStock(level.getProductId(), level.getQuantity()));
		for (StockMovement movement : movements) {
			if (movement.replenished()) {
				events.publishEvent(new StockReplenished(movement.getProductId(), movement.getStockVersion(),
						movement.getCreatedAt()));
			}
		}
	}

}

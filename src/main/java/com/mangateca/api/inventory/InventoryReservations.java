package com.mangateca.api.inventory;

import com.mangateca.api.catalog.ProductMetrics;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import com.mangateca.api.inventory.domain.StockMovement;
import com.mangateca.api.inventory.domain.StockMovementRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code inventory}, consumida por {@code order}: reserva y liberación del stock de una orden.
 * Corre siempre dentro de la transacción de quien la llama ({@code MANDATORY}); bloquea las filas de stock en orden
 * fijo de producto (research R5, R8).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class InventoryReservations {

	private final StockLevelRepository stockLevelRepository;

	private final StockMovementRepository stockMovementRepository;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final ProductMetrics productMetrics;

	public InventoryReservations(StockLevelRepository stockLevelRepository,
			StockMovementRepository stockMovementRepository, Clock clock, ApplicationEventPublisher events,
			ProductMetrics productMetrics) {
		this.productMetrics = productMetrics;
		this.stockLevelRepository = stockLevelRepository;
		this.stockMovementRepository = stockMovementRepository;
		this.clock = clock;
		this.events = events;
	}

	/**
	 * Aparta las cantidades pedidas por producto y registra un movimiento {@code ORDER} por cada una. Un producto sin
	 * fila de stock cuenta con 0. Si algún producto no alcanza devuelve {@link ReservationResult.Shortage} sin modificar
	 * nada.
	 */
	public ReservationResult reserve(UUID orderId, Map<UUID, Integer> quantities) {
		if (quantities.isEmpty()) {
			return new ReservationResult.Reserved();
		}
		List<StockLevel> levels = stockLevelRepository.findAllForUpdate(quantities.keySet());
		Map<UUID, Integer> available = new HashMap<>();
		for (StockLevel level : levels) {
			available.put(level.getProductId(), level.getQuantity());
		}
		Set<UUID> outOfStock = new HashSet<>();
		Set<UUID> insufficient = new HashSet<>();
		quantities.forEach((productId, requested) -> {
			int stock = available.getOrDefault(productId, 0);
			if (stock == 0) {
				outOfStock.add(productId);
			}
			else if (stock < requested) {
				insufficient.add(productId);
			}
		});
		if (!outOfStock.isEmpty() || !insufficient.isEmpty()) {
			return new ReservationResult.Shortage(outOfStock, insufficient);
		}
		List<StockMovement> movements = new ArrayList<>(levels.size());
		for (StockLevel level : levels) {
			movements.add(level.reserve(quantities.get(level.getProductId()), orderId, clock));
		}
		stockMovementRepository.saveAll(movements);
		levels.forEach(level -> productMetrics.updateStock(level.getProductId(), level.getQuantity()));
		return new ReservationResult.Reserved();
	}

	/**
	 * Devuelve al stock las cantidades de una orden cancelada o expirada y registra un movimiento {@code RELEASE} por
	 * cada una, aunque el producto ya no esté publicado. Una fila de stock ausente es inalcanzable (research R8) →
	 * {@link IllegalStateException}.
	 */
	public void release(UUID orderId, Map<UUID, Integer> quantities) {
		if (quantities.isEmpty()) {
			return;
		}
		List<StockLevel> levels = stockLevelRepository.findAllForUpdate(quantities.keySet());
		if (levels.size() != quantities.size()) {
			throw new IllegalStateException("falta la fila de stock de un producto de la orden");
		}
		List<StockMovement> movements = new ArrayList<>(levels.size());
		for (StockLevel level : levels) {
			movements.add(level.release(quantities.get(level.getProductId()), orderId, clock));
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

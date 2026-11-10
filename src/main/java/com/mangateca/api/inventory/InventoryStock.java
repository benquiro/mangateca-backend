package com.mangateca.api.inventory;

import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code inventory}, consumida por {@code cart}: lectura en lote de las unidades disponibles.
 * Nunca escribe stock, versión ni movimientos.
 */
@Service
@Transactional(readOnly = true)
public class InventoryStock {

	private final StockLevelRepository stockLevelRepository;

	public InventoryStock(StockLevelRepository stockLevelRepository) {
		this.stockLevelRepository = stockLevelRepository;
	}

	/** Unidades disponibles de cada producto pedido; un producto sin fila de stock cuenta con 0. */
	public Map<UUID, Integer> quantitiesOf(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Integer> quantities = new HashMap<>();
		for (UUID id : ids) {
			quantities.put(id, 0);
		}
		for (StockLevel level : stockLevelRepository.findAllById(ids)) {
			quantities.put(level.getProductId(), level.getQuantity());
		}
		return Map.copyOf(quantities);
	}

}

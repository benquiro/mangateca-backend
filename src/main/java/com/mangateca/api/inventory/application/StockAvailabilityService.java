package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Consulta pública de disponibilidad; sin {@code @PreAuthorize} (FR-015). */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class StockAvailabilityService {

	private final CatalogProducts catalogProducts;

	private final StockLevelRepository stockLevels;

	public StockAvailabilityService(CatalogProducts catalogProducts, StockLevelRepository stockLevels) {
		this.catalogProducts = catalogProducts;
		this.stockLevels = stockLevels;
	}

	/**
	 * Disponibilidad de los productos publicados entre los pedidos, sin repetidos y en el orden de la petición.
	 * Inexistentes, borradores y despublicados se omiten por igual (FR-016).
	 */
	public List<StockAvailability> find(List<UUID> productIds) {
		List<UUID> ids = List.copyOf(new LinkedHashSet<>(productIds));
		Map<UUID, ProductSnapshot> published = this.catalogProducts.findAllById(ids)
			.stream()
			.filter(product -> product.status() == ProductStatus.PUBLISHED)
			.collect(Collectors.toMap(ProductSnapshot::id, Function.identity()));
		if (published.isEmpty()) {
			return List.of();
		}
		Map<UUID, StockLevel> stock = this.stockLevels.findAllById(published.keySet())
			.stream()
			.collect(Collectors.toMap(StockLevel::getProductId, Function.identity()));
		return ids.stream()
			.filter(published::containsKey)
			.map(id -> new StockAvailability(id, stock.containsKey(id) && stock.get(id).getQuantity() > 0))
			.toList();
	}

}

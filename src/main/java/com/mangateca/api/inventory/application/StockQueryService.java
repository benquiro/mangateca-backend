package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.inventory.config.InventoryProperties;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Lecturas administrativas del stock. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
@PreAuthorize("hasRole('ADMIN')")
public class StockQueryService {

	private final CatalogProducts catalogProducts;

	private final StockLevelRepository stockLevels;

	private final InventoryProperties properties;

	public StockQueryService(CatalogProducts catalogProducts, StockLevelRepository stockLevels,
			InventoryProperties properties) {
		this.catalogProducts = catalogProducts;
		this.stockLevels = stockLevels;
		this.properties = properties;
	}

	/** Stock de un producto en cualquier estado; producto inexistente → {@link InventoryNotFoundException}. */
	public StockView getStock(UUID productId) {
		ProductSnapshot product = catalogProducts.findAllById(List.of(productId))
			.stream()
			.findFirst()
			.orElseThrow(InventoryNotFoundException::new);
		return stockLevels.findById(productId)
			.map(stock -> StockView.of(stock, properties.lowStockThreshold()))
			.orElseGet(() -> StockView.empty(productId, product.createdAt()));
	}

}

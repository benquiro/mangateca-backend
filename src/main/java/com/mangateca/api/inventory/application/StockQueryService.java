package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.config.InventoryProperties;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import com.mangateca.api.inventory.domain.StockMovement;
import com.mangateca.api.inventory.domain.StockMovementRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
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

	private final StockMovementRepository movements;

	private final InventoryProperties properties;

	public StockQueryService(CatalogProducts catalogProducts, StockLevelRepository stockLevels,
			StockMovementRepository movements, InventoryProperties properties) {
		this.catalogProducts = catalogProducts;
		this.stockLevels = stockLevels;
		this.movements = movements;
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

	/**
	 * Historial de movimientos, del más reciente al más antiguo; producto inexistente →
	 * {@link InventoryNotFoundException}. El orden es fijo: el {@code Pageable} llega sin {@code Sort}.
	 */
	public Page<StockMovement> history(UUID productId, Pageable pageable) {
		if (catalogProducts.findAllById(List.of(productId)).isEmpty()) {
			throw new InventoryNotFoundException();
		}
		return movements.findByProductIdOrderByStockVersionDesc(productId, pageable);
	}

	/**
	 * Listado de stocks ordenado por cantidad y producto. {@code lowStock} limita a cantidades hasta el umbral y
	 * {@code status}, si no es nulo, a los productos en ese estado. El orden es fijo: el {@code Pageable} llega sin
	 * {@code Sort}.
	 */
	public Page<StockLevelItem> list(boolean lowStock, @Nullable ProductStatus status, Pageable pageable) {
		Set<UUID> productIds = null;
		if (status != null) {
			productIds = catalogProducts.findIdsByStatus(status);
			if (productIds.isEmpty()) {
				return Page.empty(pageable);
			}
		}
		int threshold = properties.lowStockThreshold();
		Page<StockLevel> page = stockLevels.findPage(lowStock ? threshold : null, productIds, pageable);
		Map<UUID, ProductSnapshot> products = catalogProducts
			.findAllById(page.getContent().stream().map(StockLevel::getProductId).toList())
			.stream()
			.collect(Collectors.toMap(ProductSnapshot::id, Function.identity()));
		List<StockLevelItem> items = page.getContent()
			.stream()
			.filter(stock -> products.containsKey(stock.getProductId()))
			.map(stock -> toItem(stock, products.get(stock.getProductId()), threshold))
			.toList();
		return new PageImpl<>(items, pageable, page.getTotalElements());
	}

	private static StockLevelItem toItem(StockLevel stock, ProductSnapshot product, int threshold) {
		return new StockLevelItem(stock.getProductId(), product.title(), product.status(), stock.getQuantity(),
				stock.isLow(threshold), stock.getVersion());
	}

}

package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductMetrics;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.inventory.StockAdjusted;
import com.mangateca.api.inventory.StockReplenished;
import com.mangateca.api.inventory.config.InventoryProperties;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import com.mangateca.api.inventory.domain.StockMovement;
import com.mangateca.api.inventory.domain.StockMovementRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Ajustes de stock con bloqueo optimista y movimiento registrado en la misma transacción (research R6). */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class StockAdjustmentService {

	private final CatalogProducts catalogProducts;

	private final StockLevelRepository stockLevels;

	private final StockMovementRepository stockMovements;

	private final StockLevelCreator creator;

	private final InventoryProperties properties;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final ProductMetrics productMetrics;

	/** Transacción y sesión nuevas para comprobar la existencia tras un fallo optimista (research R6). */
	private final TransactionTemplate requiresNewReadOnly;

	public StockAdjustmentService(CatalogProducts catalogProducts, StockLevelRepository stockLevels,
			StockMovementRepository stockMovements, StockLevelCreator creator, InventoryProperties properties,
			Clock clock, ApplicationEventPublisher events, ProductMetrics productMetrics,
			PlatformTransactionManager transactionManager) {
		this.productMetrics = productMetrics;
		this.catalogProducts = catalogProducts;
		this.stockLevels = stockLevels;
		this.stockMovements = stockMovements;
		this.creator = creator;
		this.properties = properties;
		this.clock = clock;
		this.events = events;
		this.requiresNewReadOnly = new TransactionTemplate(transactionManager);
		this.requiresNewReadOnly.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.requiresNewReadOnly.setReadOnly(true);
	}

	/**
	 * Aplica el ajuste. Orden: producto existe (404) → versión (409 stale-stock-version) → stock suficiente (409
	 * insufficient-stock).
	 */
	public StockAdjustmentResult adjust(StockAdjustmentCommand cmd) {
		UUID productId = cmd.productId();
		ProductSnapshot product = catalogProducts.findAllById(List.of(productId))
			.stream()
			.findFirst()
			.orElseThrow(InventoryNotFoundException::new);
		StockLevel stock = stockLevels.findById(productId).orElseGet(() -> createStock(product));
		if (cmd.version() != stock.getVersion()) {
			throw new StaleStockVersionException();
		}
		StockMovement movement;
		try {
			movement = stock.adjust(cmd.reason(), cmd.delta(), cmd.note(), cmd.by(), clock);
		}
		catch (com.mangateca.api.inventory.domain.InsufficientStockException ex) {
			throw new InsufficientStockException();
		}
		try {
			stockLevels.saveAndFlush(stock);
			stockMovements.saveAndFlush(movement);
		}
		catch (ObjectOptimisticLockingFailureException ex) {
			Boolean exists = requiresNewReadOnly
				.execute(tx -> !catalogProducts.findAllById(List.of(productId)).isEmpty());
			if (Boolean.TRUE.equals(exists)) {
				throw new StaleStockVersionException();
			}
			throw new InventoryNotFoundException();
		}
		catch (DataIntegrityViolationException ex) {
			String constraint = ConstraintNames.of(ex).orElseThrow(() -> ex);
			switch (constraint) {
				case ConstraintNames.STOCK_MOVEMENTS_PRODUCT_VERSION_UK -> throw new StaleStockVersionException();
				case ConstraintNames.STOCK_MOVEMENTS_PRODUCT_FK -> throw new InventoryNotFoundException();
				default -> throw ex;
			}
		}
		productMetrics.updateInStock(productId, stock.isInStock());
		if (stock.getVersion() != movement.getStockVersion()) {
			throw new IllegalStateException("La versión del stock no coincide con la del movimiento");
		}
		events.publishEvent(new StockAdjusted(productId, movement.getQuantityAfter() - movement.getDelta(),
				movement.getQuantityAfter(), cmd.reason().name(), movement.getNote(), cmd.by().id(),
				cmd.by().email(), movement.getCreatedAt()));
		if (movement.replenished()) {
			events.publishEvent(
					new StockReplenished(productId, movement.getStockVersion(), movement.getCreatedAt()));
		}
		return new StockAdjustmentResult(StockView.of(stock, properties.lowStockThreshold()), movement);
	}

	/** Producto sin fila de stock (listener pendiente): la crea en su propia transacción y la carga (research R3). */
	private StockLevel createStock(ProductSnapshot product) {
		try {
			creator.createIfAbsent(product.id(), product.createdAt());
		}
		catch (DataIntegrityViolationException ex) {
			if (ConstraintNames.of(ex).filter(ConstraintNames.STOCK_LEVELS_PRODUCT_FK::equals).isPresent()) {
				throw new InventoryNotFoundException();
			}
			throw ex;
		}
		return stockLevels.findById(product.id()).orElseThrow(InventoryNotFoundException::new);
	}

}

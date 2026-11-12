package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.ProductCreated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Crea la fila de stock (cantidad 0) de cada producto nuevo del catálogo (FR-001, research R3). */
@Component
class StockLevelInitializer {

	private static final Logger log = LoggerFactory.getLogger(StockLevelInitializer.class);

	private final StockLevelCreator creator;

	StockLevelInitializer(StockLevelCreator creator) {
		this.creator = creator;
	}

	@ApplicationModuleListener
	public void on(ProductCreated event) {
		try {
			creator.createIfAbsent(event.productId(), event.occurredAt());
			log.info("Stock level initialized for product {}", event.productId());
		}
		catch (DataIntegrityViolationException ex) {
			// El borrador se eliminó antes de que corriera el listener: no hay nada que crear y el evento se completa.
			if (ConstraintNames.of(ex).filter(ConstraintNames.STOCK_LEVELS_PRODUCT_FK::equals).isEmpty()) {
				throw ex;
			}
		}
	}

}

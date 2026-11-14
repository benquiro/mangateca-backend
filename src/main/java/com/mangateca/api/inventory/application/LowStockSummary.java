package com.mangateca.api.inventory.application;

import java.util.List;

/**
 * Resumen de stock bajo entre los productos publicados: el umbral vigente, cuántos están en o bajo el umbral, cuántos
 * agotados y los {@value #MAX_PRODUCTS} más críticos (FR-013, FR-014).
 */
public record LowStockSummary(int threshold, long lowStockCount, long outOfStockCount, List<StockLevelItem> products) {

	/** Máximo de productos que lista el informe. */
	public static final int MAX_PRODUCTS = 10;

	public LowStockSummary {
		if (threshold < 0 || outOfStockCount < 0 || outOfStockCount > lowStockCount) {
			throw new IllegalArgumentException("conteos de stock bajo incoherentes");
		}
		if (products.size() > MAX_PRODUCTS) {
			throw new IllegalArgumentException("máximo " + MAX_PRODUCTS + " productos");
		}
		products = List.copyOf(products);
	}

}

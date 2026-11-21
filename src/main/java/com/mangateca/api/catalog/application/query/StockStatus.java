package com.mangateca.api.catalog.application.query;

import org.jspecify.annotations.Nullable;

/**
 * Disponibilidad pública de un producto. {@code stockQuantity} solo se revela cuando el stock es bajo (hay unidades,
 * pero no más que el umbral): nunca expone el inventario exacto.
 */
public record StockStatus(boolean available, boolean lowStock, @Nullable Integer stockQuantity) {

	/** Sin fila de métricas no hay stock. */
	public static final StockStatus OUT_OF_STOCK = new StockStatus(false, false, null);

	public static StockStatus of(boolean inStock, int quantity, int lowStockThreshold) {
		boolean low = inStock && quantity > 0 && quantity <= lowStockThreshold;
		return new StockStatus(inStock, low, low ? quantity : null);
	}

}

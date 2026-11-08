package com.mangateca.api.inventory.application;

import com.mangateca.api.inventory.domain.StockLevel;
import java.time.Instant;
import java.util.UUID;

/** Stock de un producto tal como lo ve la aplicación, con el indicador de stock bajo ya calculado. */
public record StockView(UUID productId, int quantity, boolean lowStock, long version, Instant updatedAt) {

	/** Vista de una fila de stock existente. */
	public static StockView of(StockLevel stock, int threshold) {
		return new StockView(stock.getProductId(), stock.getQuantity(), stock.isLow(threshold), stock.getVersion(),
				stock.getUpdatedAt());
	}

	/** Producto sin fila de stock todavía (el listener aún no la creó): cantidad 0 desde su creación. */
	public static StockView empty(UUID productId, Instant createdAt) {
		return new StockView(productId, 0, true, 0L, createdAt);
	}

}

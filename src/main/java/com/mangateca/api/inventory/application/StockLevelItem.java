package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.ProductStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Fila del listado de stocks: producto, estado, cantidad e indicador de stock bajo ya calculado. */
public record StockLevelItem(UUID productId, String title, ProductStatus status, int quantity, boolean lowStock,
		long version, @Nullable Instant lastMovementAt, String coverUrl) {

	public StockLevelItem(UUID productId, String title, ProductStatus status, int quantity, boolean lowStock,
			long version, String coverUrl) {
		this(productId, title, status, quantity, lowStock, version, null, coverUrl);
	}

}

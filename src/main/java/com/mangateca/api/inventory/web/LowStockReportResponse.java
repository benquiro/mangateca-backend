package com.mangateca.api.inventory.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Productos publicados con stock bajo: umbral, conteos, total en bodega y los más críticos. */
@Schema(name = "LowStockReportResponse",
		requiredProperties = { "threshold", "lowStockCount", "outOfStockCount", "totalUnits", "products" })
public record LowStockReportResponse(int threshold, long lowStockCount, long outOfStockCount, long totalUnits,
		List<Item> products) {

	/** Producto con stock bajo y su cantidad disponible. */
	@Schema(name = "LowStockProductItem", requiredProperties = { "productId", "title", "quantity", "coverUrl" })
	public record Item(UUID productId, String title, int quantity,
			@Schema(nullable = true, description = "Instante del último movimiento registrado.") @Nullable Instant lastMovementAt,
			String coverUrl) {
	}

}

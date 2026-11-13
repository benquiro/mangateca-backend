package com.mangateca.api.inventory.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/** Productos publicados con stock bajo: umbral, conteos y los más críticos, de menor a mayor cantidad. */
@Schema(name = "LowStockReportResponse",
		requiredProperties = { "threshold", "lowStockCount", "outOfStockCount", "products" })
public record LowStockReportResponse(int threshold, long lowStockCount, long outOfStockCount, List<Item> products) {

	/** Producto con stock bajo y su cantidad disponible. */
	@Schema(name = "LowStockProductItem", requiredProperties = { "productId", "title", "quantity" })
	public record Item(UUID productId, String title, int quantity) {
	}

}

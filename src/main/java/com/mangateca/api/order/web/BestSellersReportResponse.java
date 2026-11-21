package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Ranking de productos más vendidos del rango resuelto (montos en CLP, sin decimales). */
@Schema(name = "BestSellersReportResponse", requiredProperties = { "from", "to", "items" })
public record BestSellersReportResponse(LocalDate from, LocalDate to, List<Item> items) {

	/** Producto con sus unidades y monto vendidos en el rango. */
	@Schema(name = "BestSellerItem", requiredProperties = { "productId", "title", "units", "amount" })
	public record Item(UUID productId, String title, long units, long amount,
			@Schema(nullable = true, description = "Portada actual del producto; nula si ya no existe.") @Nullable String coverUrl) {
	}

}

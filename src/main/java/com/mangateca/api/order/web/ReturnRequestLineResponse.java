package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Línea devuelta: unidades con el título y el precio congelados al crear la orden. */
@Schema(name = "ReturnRequestLineResponse")
public record ReturnRequestLineResponse(UUID orderLineId, UUID productId, String title,
		@Schema(minimum = "1") int quantity, @Schema(description = "Precio al crear la orden, en CLP.") long unitPrice,
		@Schema(nullable = true, description = "Portada actual del producto; nula si ya no existe.") @Nullable String coverUrl) {
}

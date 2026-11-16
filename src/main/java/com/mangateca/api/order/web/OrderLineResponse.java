package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** Línea congelada de la orden; el dinero en CLP como entero. */
@Schema(name = "OrderLineResponse")
public record OrderLineResponse(
		@Schema(description = "Identificador de la línea; es el `orderLineId` de las solicitudes de devolución.") UUID id,
		UUID productId, @Schema(description = "Título al crear la orden.") String title,
		@Schema(description = "Precio al crear la orden.") long unitPrice,
		@Schema(minimum = "1", maximum = "10") int quantity, long subtotal) {
}

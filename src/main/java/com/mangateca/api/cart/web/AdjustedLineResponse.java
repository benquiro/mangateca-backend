package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** Línea del invitado que no se pudo sumar completa al carrito del cliente. */
@Schema(description = "Línea recortada u omitida en la fusión")
public record AdjustedLineResponse(UUID productId,
		@Schema(description = "Unidades que quedarían sin límites: las del cliente más las del invitado.") int requestedQuantity,
		@Schema(minimum = "0",
				description = "Unidades que quedaron en esa línea del carrito del cliente; 0 si no existe.") int resultingQuantity,
		@Schema(description = "LINE_MAXIMUM (más de 10 por línea), STOCK (más que el stock), CART_FULL (50 líneas) o UNAVAILABLE (agotado o no publicado).",
				allowableValues = { "LINE_MAXIMUM", "STOCK", "CART_FULL", "UNAVAILABLE" }) String reason) {

}

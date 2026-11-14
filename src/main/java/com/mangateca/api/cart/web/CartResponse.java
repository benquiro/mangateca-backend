package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Carrito completo del cliente; montos y {@code totalQuantity} consideran solo las líneas {@code AVAILABLE}.
 */
@Schema(description = "Carrito del cliente autenticado")
public record CartResponse(
		@ArraySchema(maxItems = 50,
				arraySchema = @Schema(description = "En el orden en que se agregó cada producto por primera vez.")) List<CartItemResponse> items,
		@Schema(minimum = "0", description = "Suma de subtotales de las líneas AVAILABLE.") long productsSubtotal,
		@Schema(minimum = "0",
				description = "Tarifa plana, o 0 si productsSubtotal >= umbral o no hay líneas disponibles.") long shippingCost,
		@Schema(minimum = "0",
				description = "Total a pagar: productsSubtotal + shippingCost. Desde 1.1.0 incluye el envío.") long total,
		@Schema(minimum = "0",
				description = "Cuánto falta para el envío gratis; 0 si ya se alcanzó.") long missingForFreeShipping,
		@Schema(description = "Suma de cantidades de las líneas AVAILABLE.") int totalQuantity) {

}

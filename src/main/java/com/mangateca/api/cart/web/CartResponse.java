package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Carrito completo del cliente; {@code total} y {@code totalQuantity} suman solo las líneas AVAILABLE. */
@Schema(description = "Carrito del cliente autenticado")
public record CartResponse(
		@ArraySchema(maxItems = 50,
				arraySchema = @Schema(description = "En el orden en que se agregó cada producto por primera vez.")) List<CartItemResponse> items,
		@Schema(description = "Suma de subtotales de las líneas AVAILABLE.") long total,
		@Schema(description = "Suma de cantidades de las líneas AVAILABLE.") int totalQuantity) {

}

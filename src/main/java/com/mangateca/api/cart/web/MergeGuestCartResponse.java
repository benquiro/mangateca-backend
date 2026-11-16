package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Carrito del cliente tras la fusión y las líneas del invitado que se recortaron u omitieron. */
@Schema(description = "Resultado de fusionar un carrito de invitado")
public record MergeGuestCartResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) CartResponse cart,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Vacío si todas las líneas se sumaron completas.") List<AdjustedLineResponse> adjustedLines) {

}

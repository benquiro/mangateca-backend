package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code PUT /api/v1/carts/me/items/{productId}}: cantidad absoluta de la línea. */
@Schema(description = "Cantidad absoluta de la línea")
public record SetCartItemQuantityRequest(@NotNull @Min(value = 1,
		message = AddCartItemRequest.QUANTITY_MESSAGE) @Max(value = 10,
				message = AddCartItemRequest.QUANTITY_MESSAGE) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
						minimum = "1", maximum = "10") @Nullable Integer quantity) {

}

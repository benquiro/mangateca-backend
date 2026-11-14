package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code POST /api/v1/orders}. */
@Schema(name = "PlaceOrderRequest")
public record PlaceOrderRequest(
		@NotNull @PositiveOrZero @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "0", format = "int64",
				description = "Total a pagar que el cliente vio en el carrito (productos + envío, CLP).") @Nullable Long expectedTotal,
		@NotNull @Valid @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable ShippingAddressRequest shippingAddress) {
}

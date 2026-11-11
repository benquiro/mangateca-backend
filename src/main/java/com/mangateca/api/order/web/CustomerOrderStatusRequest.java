package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/orders/{orderId}/status}. {@code status} es un {@code String} para que un valor
 * desconocido también responda 400 con {@code errors[].field = "status"} (research R9).
 */
@Schema(name = "CustomerOrderStatusRequest")
public record CustomerOrderStatusRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		allowableValues = "CANCELLED", description = "El cliente solo puede cancelar su orden.")
@NotNull @Pattern(regexp = "CANCELLED", message = "el único estado admitido es CANCELLED") @Nullable String status) {
}

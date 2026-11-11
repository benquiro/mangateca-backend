package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/admin/orders/{orderId}/status}. {@code status} es un {@code String} para que un valor
 * desconocido también responda 400 con {@code errors[].field = "status"} (research R9).
 */
@Schema(name = "AdminOrderStatusRequest")
public record AdminOrderStatusRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		allowableValues = { "SHIPPED", "DELIVERED" },
		description = "SHIPPED (desde PAID) o DELIVERED (desde SHIPPED).")
@NotNull @Pattern(regexp = "SHIPPED|DELIVERED", message = "solo se admite SHIPPED o DELIVERED") @Nullable String status) {
}

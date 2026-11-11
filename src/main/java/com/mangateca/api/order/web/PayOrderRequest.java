package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code POST /api/v1/orders/{orderId}/payments}. {@link #toString()} no expone el token (FR-010). */
@Schema(name = "PayOrderRequest")
public record PayOrderRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 100,
		description = "Medio de pago para la pasarela simulada. `tok_declined` se rechaza siempre. Nunca se almacena ni se devuelve.")
@NotBlank @Size(max = 100) @Nullable String paymentToken) {

	@Override
	public String toString() {
		return "PayOrderRequest[paymentToken=***]";
	}

}

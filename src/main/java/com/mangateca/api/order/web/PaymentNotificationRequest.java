package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo mínimo imitado de Mercado Pago para {@code POST /api/v1/webhooks/payments} (FR-023, FR-026,
 * contracts/payments.yaml).
 */
@Schema(name = "PaymentNotification")
public record PaymentNotificationRequest(
		@Schema(example = "payment.updated") @Nullable String action,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = "payment") @NotBlank @Pattern(
				regexp = "payment") @Nullable String type,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @Valid @Nullable Data data) {

	@Schema(name = "PaymentNotificationData")
	public record Data(
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64) @NotBlank @Size(
					max = 64) @Nullable String id) {
	}

}

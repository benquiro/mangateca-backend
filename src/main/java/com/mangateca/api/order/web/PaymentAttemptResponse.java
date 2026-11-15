package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.PaymentAttemptResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Intento de pago. Sin datos del medio de pago. */
@Schema(name = "PaymentAttemptResponse", description = "Sin datos del medio de pago.")
public record PaymentAttemptResponse(
		@io.swagger.v3.oas.annotations.media.Schema(
				allowableValues = { "PENDING", "APPROVED", "DECLINED" }) PaymentAttemptResult result,
		long amount, String gatewayReference,
		Instant attemptedAt) {
}

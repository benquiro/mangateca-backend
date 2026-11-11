package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Reembolso de una orden pagada cancelada por la tienda (FR-005, FR-013). */
@Schema(name = "RefundResponse")
public record RefundResponse(@Schema(description = "Total de la orden en CLP.") long amount,
		@Schema(maxLength = 64, description = "Referencia del reembolso.") String gatewayReference,
		@Schema(maxLength = 64, description = "Referencia del pago aprobado reembolsado.") String paymentGatewayReference,
		Instant refundedAt) {
}

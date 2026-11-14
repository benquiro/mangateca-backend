package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.RefundReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Reembolso de una orden pagada cancelada por la tienda o por aprobación tardía (FR-005, FR-013, FR-042). */
@Schema(name = "RefundResponse")
public record RefundResponse(@Schema(description = "Total de la orden en CLP.") long amount,
		@Schema(maxLength = 64, description = "Referencia del reembolso.") String gatewayReference,
		@Schema(maxLength = 64, description = "Referencia del pago aprobado reembolsado.") String paymentGatewayReference,
		@Schema(description = "Motivo del reembolso: ADMIN_CANCELLATION o LATE_APPROVAL.") RefundReason reason,
		Instant refundedAt) {
}

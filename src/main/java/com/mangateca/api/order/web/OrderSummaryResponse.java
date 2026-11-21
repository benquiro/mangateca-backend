package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** Resumen de una orden propia en el listado del cliente; el dinero en CLP como entero. */
@Schema(name = "OrderSummaryResponse")
public record OrderSummaryResponse(UUID id, Instant createdAt, OrderStatus status,
		@Schema(minimum = "1") long productsSubtotal,
		@Schema(minimum = "0", description = "Fijado al crear la orden; 0 en órdenes anteriores a 1.1.0.") long shippingCost,
		@Schema(minimum = "1",
				description = "productsSubtotal + shippingCost; monto cobrado y reembolsado. Desde 1.1.0 incluye el envío.") long total,
		int totalQuantity,
		@Schema(description = "Límite para pagar; pasado ese instante una orden PENDING_PAYMENT se cancela sola.") Instant paymentDeadline) {
}

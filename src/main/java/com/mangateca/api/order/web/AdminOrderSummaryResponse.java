package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** Resumen de una orden en el listado del administrador: el de {@link OrderSummaryResponse} más el cliente. */
@Schema(name = "AdminOrderSummaryResponse")
public record AdminOrderSummaryResponse(UUID id, Instant createdAt, OrderStatus status,
		@Schema(minimum = "1") long productsSubtotal,
		@Schema(minimum = "0", description = "Fijado al crear la orden; 0 en órdenes anteriores a 1.1.0.") long shippingCost,
		@Schema(minimum = "1",
				description = "productsSubtotal + shippingCost; monto cobrado y reembolsado. Desde 1.1.0 incluye el envío.") long total,
		int totalQuantity, UUID customerId,
		@Schema(format = "email", description = "Correo del cliente al crear la orden.") String customerEmail) {
}

package com.mangateca.api.order.web;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** Resumen de una orden en el listado del administrador: el de {@link OrderSummaryResponse} más el cliente y motivo de cancelación (punto 10). */
@Schema(name = "AdminOrderSummaryResponse")
public record AdminOrderSummaryResponse(UUID id, Instant createdAt, OrderStatus status,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable CancellationReason cancellationReason,
		@Schema(minimum = "1") long productsSubtotal,
		@Schema(minimum = "0", description = "Fijado al crear la orden; 0 en órdenes anteriores a 1.1.0.") long shippingCost,
		@Schema(minimum = "1",
				description = "productsSubtotal + shippingCost; monto cobrado y reembolsado. Desde 1.1.0 incluye el envío.") long total,
		int totalQuantity, UUID customerId, String customerName,
		@Schema(format = "email", description = "Correo del cliente al crear la orden.") String customerEmail) {
}

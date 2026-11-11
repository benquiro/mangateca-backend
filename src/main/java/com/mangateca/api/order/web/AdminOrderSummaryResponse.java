package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** Resumen de una orden en el listado del administrador: el de {@link OrderSummaryResponse} más el cliente. */
@Schema(name = "AdminOrderSummaryResponse")
public record AdminOrderSummaryResponse(UUID id, Instant createdAt, OrderStatus status, long total, int totalQuantity,
		UUID customerId, @Schema(format = "email", description = "Correo del cliente al crear la orden.") String customerEmail) {
}

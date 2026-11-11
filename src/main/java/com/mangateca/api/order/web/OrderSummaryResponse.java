package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** Resumen de una orden propia en el listado del cliente; el dinero en CLP como entero. */
@Schema(name = "OrderSummaryResponse")
public record OrderSummaryResponse(UUID id, Instant createdAt, OrderStatus status, long total, int totalQuantity) {
}

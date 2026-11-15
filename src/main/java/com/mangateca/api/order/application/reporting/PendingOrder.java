package com.mangateca.api.order.application.reporting;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.domain.OrderStatus;
import java.time.Instant;
import java.util.UUID;

/** Orden pendiente: espera el despacho si está {@code PAID} (desde el pago) o el pago si no (desde la creación). */
public record PendingOrder(UUID id, OrderStatus status, Money total, int totalQuantity, Instant waitingSince) {

}

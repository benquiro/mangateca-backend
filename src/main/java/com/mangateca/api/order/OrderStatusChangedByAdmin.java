package com.mangateca.api.order;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * API pública del módulo {@code order}, consumida por {@code audit}: se publica dentro de la
 * transacción de un cambio de estado hecho por un administrador (avance del despacho o
 * cancelación). {@code refundReference} es la referencia del reembolso cuando se canceló una orden
 * pagada. No se publica por las cancelaciones del cliente ni por las expiraciones.
 */
public record OrderStatusChangedByAdmin(
    UUID orderId,
    String previousStatus,
    String newStatus,
    @Nullable String note,
    @Nullable String refundReference,
    UUID changedBy,
    String changedByEmail,
    Instant occurredAt) {

  public OrderStatusChangedByAdmin {
    Objects.requireNonNull(orderId, "orderId");
    Objects.requireNonNull(previousStatus, "previousStatus");
    Objects.requireNonNull(newStatus, "newStatus");
    Objects.requireNonNull(changedBy, "changedBy");
    Objects.requireNonNull(changedByEmail, "changedByEmail");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (previousStatus.isBlank() || newStatus.isBlank()) {
      throw new IllegalArgumentException("los estados no pueden estar en blanco");
    }
    if (previousStatus.equals(newStatus)) {
      throw new IllegalArgumentException("el estado anterior y el nuevo no pueden ser iguales");
    }
    if (changedByEmail.isBlank()) {
      throw new IllegalArgumentException("changedByEmail no puede estar en blanco");
    }
  }
}

package com.mangateca.api.inventory;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * API pública del módulo {@code inventory}, consumida por {@code audit}: se publica dentro de la
 * transacción de un ajuste manual de stock hecho por un administrador. No se publica por las
 * reservas ni liberaciones de las órdenes. {@code reason} es el nombre del motivo del ajuste.
 */
public record StockAdjusted(
    UUID productId,
    int previousQuantity,
    int newQuantity,
    String reason,
    @Nullable String note,
    UUID changedBy,
    String changedByEmail,
    Instant occurredAt) {

  public StockAdjusted {
    Objects.requireNonNull(productId, "productId");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(changedBy, "changedBy");
    Objects.requireNonNull(changedByEmail, "changedByEmail");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (previousQuantity == newQuantity) {
      throw new IllegalArgumentException("la cantidad anterior y la nueva no pueden ser iguales");
    }
    if (reason.isBlank()) {
      throw new IllegalArgumentException("reason no puede estar en blanco");
    }
    if (changedByEmail.isBlank()) {
      throw new IllegalArgumentException("changedByEmail no puede estar en blanco");
    }
  }
}

package com.mangateca.api.catalog;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * API pública del módulo {@code catalog}, consumida por {@code audit}: se publica dentro de la
 * transacción del cambio cuando un administrador crea un producto (sin precio anterior) o reemplaza
 * uno cambiando su precio. Solo cambios administrativos.
 */
public record ProductPriceChanged(
    UUID productId,
    @Nullable BigDecimal previousPrice,
    BigDecimal newPrice,
    String currency,
    UUID changedBy,
    String changedByEmail,
    Instant occurredAt) {

  public ProductPriceChanged {
    Objects.requireNonNull(productId, "productId");
    Objects.requireNonNull(newPrice, "newPrice");
    Objects.requireNonNull(currency, "currency");
    Objects.requireNonNull(changedBy, "changedBy");
    Objects.requireNonNull(changedByEmail, "changedByEmail");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (changedByEmail.isBlank()) {
      throw new IllegalArgumentException("changedByEmail no puede estar en blanco");
    }
    if (previousPrice != null && previousPrice.compareTo(newPrice) == 0) {
      throw new IllegalArgumentException("el precio anterior y el nuevo no pueden ser iguales");
    }
  }
}

package com.mangateca.api.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Evento de dominio publicado cuando un administrador bloquea o desbloquea una cuenta. Solo se
 * publica ante un cambio efectivo del estado. No contiene correo, nombre ni datos sensibles.
 */
public record UserStatusChanged(
    UUID userId,
    UUID changedBy,
    AccountStatus previous,
    AccountStatus current,
    Instant occurredAt) {

  public UserStatusChanged {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(changedBy, "changedBy");
    Objects.requireNonNull(previous, "previous");
    Objects.requireNonNull(current, "current");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (previous == current) {
      throw new IllegalArgumentException("previous and current status must differ");
    }
  }
}

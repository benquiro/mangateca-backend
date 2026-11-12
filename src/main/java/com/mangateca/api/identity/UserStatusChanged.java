package com.mangateca.api.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Evento de dominio publicado cuando un administrador bloquea o desbloquea una cuenta. Solo se
 * publica ante un cambio efectivo del estado. Lleva el correo del administrador autor (para la
 * auditoría); no contiene el de la cuenta cambiada, su nombre ni datos sensibles.
 */
public record UserStatusChanged(
    UUID userId,
    UUID changedBy,
    String changedByEmail,
    AccountStatus previous,
    AccountStatus current,
    Instant occurredAt) {

  public UserStatusChanged {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(changedBy, "changedBy");
    Objects.requireNonNull(changedByEmail, "changedByEmail");
    if (changedByEmail.isBlank()) {
      throw new IllegalArgumentException("changedByEmail must not be blank");
    }
    Objects.requireNonNull(previous, "previous");
    Objects.requireNonNull(current, "current");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (previous == current) {
      throw new IllegalArgumentException("previous and current status must differ");
    }
  }
}

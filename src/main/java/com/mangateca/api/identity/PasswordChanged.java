package com.mangateca.api.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Evento de dominio publicado al cambiar la contrasena. No contiene correo, nombre, contrasenas ni
 * hashes (FR-019, FR-022).
 */
public record PasswordChanged(UUID userId, Instant occurredAt) {

  public PasswordChanged {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(occurredAt, "occurredAt");
  }
}

package com.mangateca.api.audit.domain;

import java.util.Objects;
import java.util.UUID;

/** Administrador que hizo el cambio: su id y el correo que tenía en ese momento. */
public record AuditActor(UUID id, String email) {

  /** Longitud máxima del correo (coincide con la columna). */
  public static final int MAX_EMAIL_LENGTH = 254;

  public AuditActor {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(email, "email");
    if (email.isBlank() || email.length() > MAX_EMAIL_LENGTH) {
      throw new IllegalArgumentException(
          "el correo del autor no puede estar en blanco ni superar " + MAX_EMAIL_LENGTH);
    }
  }
}

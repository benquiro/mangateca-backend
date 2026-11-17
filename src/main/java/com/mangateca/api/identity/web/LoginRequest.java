package com.mangateca.api.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** Cuerpo de login; toString omite credenciales. */
public record LoginRequest(
    @Schema(example = "ana@example.com", maxLength = 254) @NotBlank
        @Size(max = 254, message = "el correo admite como máximo 254 caracteres") @Nullable String email,
    @Schema(format = "password", accessMode = Schema.AccessMode.WRITE_ONLY, maxLength = 128) @NotBlank
        @Size(max = 128, message = "la contraseña admite como máximo 128 caracteres") @Nullable String password) {

  @Override
  public String toString() {
    return "LoginRequest[]";
  }
}

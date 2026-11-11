package com.mangateca.api.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;

/** Cambio de contrasena. {@link #toString()} no muestra valores. */
public record ChangePasswordRequest(
    @Schema(
            format = "password",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Nullable String currentPassword,
    @Schema(
            description = "Como máximo 72 bytes UTF-8; distinta de la actual.",
            format = "password",
            minLength = 8,
            maxLength = 64,
            accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @ValidPassword
        @Nullable String newPassword) {

  @Override
  public String toString() {
    return "ChangePasswordRequest[]";
  }
}

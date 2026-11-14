package com.mangateca.api.identity.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Restablecimiento de contraseña con el token del enlace. {@code token} no lleva {@code @Size}: un token de
 * longitud anómala produce el error genérico del token, no uno de validación distinguible (research R3, R12).
 * Cualquier otro campo produce 400 (FR-019).
 */
public record PasswordResetRequest(
    @Schema(
            description = "Token del enlace de recuperación (43 caracteres Base64 URL).",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Nullable String token,
    @Schema(
            description = "8-64 caracteres y como máximo 72 bytes en UTF-8.",
            format = "password",
            minLength = 8,
            maxLength = 64,
            accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @ValidPassword
        @Nullable String newPassword,
    @Schema(hidden = true)
        @JsonAnySetter
        @Size(max = 0, message = "no se admiten campos distintos de token y newPassword")
        @Nullable Map<String, Object> unknownFields) {

  @Override
  public String toString() {
    return "PasswordResetRequest[]";
  }
}

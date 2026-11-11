package com.mangateca.api.identity.web;

import com.mangateca.api.identity.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/admin/users/{userId}/status}. {@code email}, {@code password},
 * {@code role} y {@code enabled} existen solo para rechazarlos con 400 en su campo.
 */
public record AdminUserStatusRequest(
    @Schema(
            description = "Ausente o desconocido => 400 en `status`.",
            allowableValues = {"ENABLED", "BLOCKED"},
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "status es obligatorio")
        @Pattern(regexp = "ENABLED|BLOCKED", message = "status debe ser ENABLED o BLOCKED")
        @Nullable String status,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String email,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String password,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String role,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        Boolean enabled) {

  /** Estado pedido; solo valido tras la validacion del cuerpo. */
  public AccountStatus target() {
    return AccountStatus.valueOf(status);
  }

  @Override
  public String toString() {
    return "AdminUserStatusRequest[]";
  }
}

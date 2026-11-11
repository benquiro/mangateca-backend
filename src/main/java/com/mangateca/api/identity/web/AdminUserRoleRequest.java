package com.mangateca.api.identity.web;

import com.mangateca.api.identity.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/admin/users/{userId}/role}. {@code email}, {@code password},
 * {@code status} y {@code enabled} existen solo para rechazarlos con 400 en su campo.
 */
public record AdminUserRoleRequest(
    @Schema(
            description = "Ausente o desconocido => 400 en `role`.",
            allowableValues = {"CUSTOMER", "ADMIN"},
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "role es obligatorio")
        @Pattern(regexp = "CUSTOMER|ADMIN", message = "role debe ser CUSTOMER o ADMIN")
        @Nullable String role,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String email,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String password,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String status,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        Boolean enabled) {

  /** Rol pedido; solo valido tras la validacion del cuerpo. */
  public Role target() {
    return Role.valueOf(role);
  }

  @Override
  public String toString() {
    return "AdminUserRoleRequest[]";
  }
}

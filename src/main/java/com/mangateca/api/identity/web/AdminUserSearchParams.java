package com.mangateca.api.identity.web;

import com.mangateca.api.identity.AccountStatus;
import com.mangateca.api.identity.Role;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;

/**
 * Filtros de {@code GET /api/v1/admin/users}. Un {@code role} o {@code status} desconocido falla en
 * el enlace de datos y responde 400 con su campo. {@code q} se recorta: vacio no filtra y mas de
 * 100 caracteres tras recortar responde 400 en {@code q}.
 */
@ParameterObject
public record AdminUserSearchParams(
    @Parameter(description = "Rol de la cuenta. Valor desconocido => 400 en `role`.")
        @Nullable Role role,
    @Parameter(description = "Estado administrativo. Valor desconocido => 400 en `status`.")
        @Nullable AccountStatus status,
    @Parameter(
            description =
                "Texto contenido en el correo o el nombre visible, sin distinguir mayusculas. Se"
                    + " recorta; mas de 100 caracteres => 400 en `q`.")
        @Size(max = 100, message = "q debe tener como maximo 100 caracteres")
        @Nullable String q) {

  public AdminUserSearchParams {
    if (q != null) {
      String trimmed = q.trim();
      q = trimmed.isEmpty() ? null : trimmed;
    }
  }
}

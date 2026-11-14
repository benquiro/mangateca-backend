package com.mangateca.api.identity.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Solicitud de recuperación de contraseña. Cualquier campo distinto de {@code email} produce 400 (FR-019, research R18: ignoreUnknown no basta porque Boot desactiva FAIL_ON_UNKNOWN_PROPERTIES). */
public record PasswordRecoveryRequest(
    @Schema(
            description = "Se recorta y se compara sin distinguir capitalización.",
            example = "ana@example.com")
        @NotBlank
        @Email
        @Size(max = 254)
        @Nullable String email,
    @Schema(hidden = true)
        @JsonAnySetter
        @Size(max = 0, message = "no se admiten campos distintos de email")
        @Nullable Map<String, Object> unknownFields) {

  public PasswordRecoveryRequest {
    email = email == null ? null : email.strip();
  }

  @Override
  public String toString() {
    return "PasswordRecoveryRequest[]";
  }
}

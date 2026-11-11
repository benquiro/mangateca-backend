package com.mangateca.api.identity.web;

import com.mangateca.api.identity.domain.PhoneChange;
import com.mangateca.api.identity.domain.PhoneNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Actualizacion parcial del perfil. Campo ausente o {@code null} se conserva; {@code phone} vacio
 * elimina el telefono. {@code email}, {@code role} y {@code enabled} existen solo para rechazarlos.
 */
public record UpdateProfileRequest(
    @Schema(
            description = "Se recorta; ausente o null se conserva.",
            example = "Ana Pérez",
            nullable = true,
            minLength = 1,
            maxLength = 100)
        @Size(min = 1, max = 100)
        @Nullable String displayName,
    @Schema(
            description =
                "Formato internacional (+ y 8 a 15 dígitos; se ignoran espacios, guiones, puntos y"
                    + " paréntesis). Ausente o null se conserva; vacío lo elimina.",
            example = "+56912345678",
            nullable = true)
        @ValidPhone
        @Nullable String phone,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String email,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        String role,
    @Schema(description = "Debe estar ausente o ser null.", nullable = true) @Null @Nullable
        Boolean enabled) {

  public UpdateProfileRequest {
    displayName = displayName == null ? null : displayName.strip();
  }

  /** Traduce {@code phone}: {@code null} conserva, en blanco elimina y otro valor reemplaza. */
  public PhoneChange phoneChange() {
    if (phone == null) {
      return new PhoneChange.Keep();
    }
    if (phone.isBlank()) {
      return new PhoneChange.Remove();
    }
    return new PhoneChange.Set(PhoneNumber.parse(phone));
  }

  @Override
  public String toString() {
    return "UpdateProfileRequest[]";
  }
}

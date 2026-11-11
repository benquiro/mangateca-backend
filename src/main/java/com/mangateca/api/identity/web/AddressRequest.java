package com.mangateca.api.identity.web;

import com.mangateca.api.identity.domain.AddressDetails;
import com.mangateca.api.identity.domain.ChileanRegion;
import com.mangateca.api.identity.domain.PhoneNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Alta o reemplazo completo de una direccion. Los textos se recortan; {@code complement} y {@code
 * postalCode} vacios quedan {@code null}. {@code region} llega como texto para que un codigo
 * invalido produzca un error por campo (R4). {@code makeDefault} es {@code Boolean} porque es
 * opcional (ausente o {@code null} = {@code false}): un {@code boolean} ausente lo rechaza Jackson
 * sin error por campo.
 */
public record AddressRequest(
    @Schema(example = "Ana Pérez", minLength = 1, maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 100)
        @Nullable String recipient,
    @Schema(
            description =
                "Formato internacional (+ y 8 a 15 dígitos; se ignoran espacios, guiones, puntos y"
                    + " paréntesis).",
            example = "+56912345678",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @ValidPhone
        @Nullable String phone,
    @Schema(
            description = "Calle y número.",
            example = "Av. Providencia 123",
            minLength = 1,
            maxLength = 150,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 150)
        @Nullable String street,
    @Schema(description = "Depto., oficina.", maxLength = 100, nullable = true)
        @Size(max = 100)
        @Nullable String complement,
    @Schema(example = "Providencia", minLength = 1, maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 100)
        @Nullable String commune,
    @Schema(
            description = "Código ISO 3166-2:CL sin prefijo.",
            implementation = ChileanRegion.class,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Pattern(regexp = ChileanRegion.CODES)
        @Nullable String region,
    @Schema(pattern = "^[0-9]{7}$", nullable = true, example = "7500000")
        @Pattern(regexp = "^[0-9]{7}$")
        @Nullable String postalCode,
    @Schema(defaultValue = "false") Boolean makeDefault) {

  public AddressRequest {
    recipient = strip(recipient);
    phone = strip(phone);
    street = strip(street);
    complement = emptyToNull(strip(complement));
    commune = strip(commune);
    region = strip(region);
    postalCode = emptyToNull(strip(postalCode));
    makeDefault = Boolean.TRUE.equals(makeDefault);
  }

  /** Solo se invoca tras la validacion: los obligatorios no son nulos. */
  public AddressDetails toDetails() {
    return new AddressDetails(
        Objects.requireNonNull(recipient),
        PhoneNumber.parse(Objects.requireNonNull(phone)),
        Objects.requireNonNull(street),
        complement,
        Objects.requireNonNull(commune),
        ChileanRegion.valueOf(Objects.requireNonNull(region)),
        postalCode);
  }

  private static @Nullable String strip(@Nullable String value) {
    return value == null ? null : value.strip();
  }

  private static @Nullable String emptyToNull(@Nullable String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  /** No expone los datos: son personales y no deben llegar a los logs. */
  @Override
  public String toString() {
    return "AddressRequest[]";
  }
}

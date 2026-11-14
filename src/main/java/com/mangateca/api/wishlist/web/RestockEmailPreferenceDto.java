package com.mangateca.api.wishlist.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT} de la preferencia de correo de reposición. Cualquier campo distinto de {@code enabled}
 * produce 400 (FR-019, research R18).
 */
public record RestockEmailPreferenceDto(
		@Schema(description = "Si el cliente recibe correo cuando un producto de su lista vuelve a tener stock.",
				requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @Nullable Boolean enabled,
		@Schema(hidden = true) @JsonAnySetter @Size(max = 0, message = "no se admiten campos distintos de enabled") @Nullable Map<String, Object> unknownFields) {

}

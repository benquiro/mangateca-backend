package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code moveCollection}: la posición destino de la colección. */
@Schema(description = "Posición destino. Si otra colección la ocupa, esa y las siguientes suben un puesto.")
public record AdminCollectionPositionRequest(
		@NotNull(message = "La posición es obligatoria") @Min(value = 0, message = "La posición debe ser 0 o mayor") @Nullable Integer position) {
}

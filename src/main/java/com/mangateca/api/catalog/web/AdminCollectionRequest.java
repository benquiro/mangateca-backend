package com.mangateca.api.catalog.web;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.Collection;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cuerpo de alta o edición de una colección; reemplaza todos los campos (la lista de productos va aparte). */
public record AdminCollectionRequest(
		@Schema(description = "Identificador legible único: minúsculas, dígitos y guiones", example = "coleccionismo")
		@NotBlank(message = "El identificador legible es obligatorio")
		@Size(max = Collection.SLUG_MAX_LENGTH, message = "El identificador legible no puede superar los 80 caracteres")
		@Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$", message = "El identificador legible solo admite minúsculas, dígitos y guiones") @Nullable String slug,
		@NotBlank(message = "El título es obligatorio")
		@Size(max = Collection.TITLE_MAX_LENGTH, message = "El título no puede superar los 150 caracteres") @Nullable String title,
		@Schema(nullable = true)
		@Size(max = Collection.DESCRIPTION_MAX_LENGTH, message = "La descripción no puede superar los 2.000 caracteres") @Nullable String description,
		@Schema(description = "Imagen: dirección https", nullable = true)
		@Pattern(regexp = "^https://\\S+$", message = "La imagen debe ser una dirección https") @Nullable String imageUrl,
		@Schema(description = "Posición de visualización (0 o mayor)", minimum = "0")
		@NotNull(message = "La posición es obligatoria") @Min(value = 0, message = "La posición debe ser 0 o mayor") @Nullable Integer position) {

}

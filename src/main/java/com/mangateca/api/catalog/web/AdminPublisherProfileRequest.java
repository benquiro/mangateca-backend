package com.mangateca.api.catalog.web;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.Product;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cuerpo de edición de la ficha de una editorial; reemplaza ambos campos y {@code null} los borra. */
public record AdminPublisherProfileRequest(
		@Schema(description = "Descripción, hasta 2.000 caracteres", nullable = true)
		@MaxStrippedLength(value = 2000, message = "La descripción no puede superar los 2.000 caracteres") @Nullable String description,
		@Schema(description = "Imagen: dirección https", nullable = true)
		@Size(max = Product.COVER_URL_MAX_LENGTH, message = "La imagen no puede superar los 2.048 caracteres")
		@Pattern(regexp = Product.COVER_URL_REGEX, message = "La imagen debe ser una dirección https") @Nullable String imageUrl) {

}

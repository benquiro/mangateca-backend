package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.Series;
import jakarta.validation.constraints.NotBlank;

/** Cuerpo de alta/edición de series. */
public record AdminSeriesRequest(
		@NotBlank(message = "El nombre es obligatorio")
		@MaxStrippedLength(value = Series.NAME_MAX_LENGTH, message = "El nombre no puede superar los 200 caracteres") String name,
		@NotBlank(message = "La descripción es obligatoria") String description) {
}

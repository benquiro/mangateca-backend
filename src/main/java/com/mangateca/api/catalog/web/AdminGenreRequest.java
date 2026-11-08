package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.Genre;
import jakarta.validation.constraints.NotBlank;

/** Cuerpo de alta/renombrado de géneros. */
public record AdminGenreRequest(
		@NotBlank(message = "El nombre es obligatorio")
		@MaxStrippedLength(value = Genre.NAME_MAX_LENGTH, message = "El nombre no puede superar los 100 caracteres") String name) {
}

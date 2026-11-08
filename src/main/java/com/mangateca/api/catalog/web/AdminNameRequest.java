package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.Author;
import jakarta.validation.constraints.NotBlank;

/** Cuerpo de alta/renombrado de autores y editoriales. */
public record AdminNameRequest(
		@NotBlank(message = "El nombre es obligatorio")
		@MaxStrippedLength(value = Author.NAME_MAX_LENGTH, message = "El nombre no puede superar los 200 caracteres") String name) {
}

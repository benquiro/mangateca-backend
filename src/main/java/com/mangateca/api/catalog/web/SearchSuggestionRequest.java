package com.mangateca.api.catalog.web;

import org.springdoc.core.annotations.ParameterObject;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Parámetro de las sugerencias: texto de hasta 100 caracteres; con menos de 2 útiles devuelve listas vacías. */
@ParameterObject
public record SearchSuggestionRequest(
		@Parameter(description = "Texto a completar, de hasta 100 caracteres. Cada palabra es un prefijo («on pi» encuentra «One Piece»), sin distinguir mayúsculas ni tildes. Con menos de 2 caracteres útiles devuelve listas vacías.", required = true) @NotNull(message = "q es obligatorio") @Size(max = 100, message = "q debe tener como máximo 100 caracteres") String q) {

}

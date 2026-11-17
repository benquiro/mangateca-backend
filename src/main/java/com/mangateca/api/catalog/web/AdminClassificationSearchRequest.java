package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;

/** Búsqueda opcional por nombre en los listados administrativos de clasificaciones y series (punto 14). */
@ParameterObject
public record AdminClassificationSearchRequest(
		@Parameter(description = "Texto de búsqueda por nombre (hasta 100 caracteres, sin distinguir mayúsculas ni tildes); en blanco se ignora.")
		@Size(max = 100, message = "q debe tener como máximo 100 caracteres") @Nullable String q) {
}

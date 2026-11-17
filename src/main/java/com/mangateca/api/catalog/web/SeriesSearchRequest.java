package com.mangateca.api.catalog.web;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;

import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.SeriesSearchCriteria;

/** Filtros opcionales del listado público de series (punto 2). */
@ParameterObject
public record SeriesSearchRequest(
		@Parameter(description = "Filtra series que tengan al menos un volumen publicado de este tipo (`MANGA`, `LIBRO`, `COMIC`).")
		@Nullable ProductType type,
		@Parameter(description = "Filtra series que tengan al menos un volumen publicado con este género.")
		@Nullable UUID genreId,
		@Parameter(description = "Filtra series que tengan al menos un volumen publicado de este autor.")
		@Nullable UUID authorId,
		@Parameter(description = "Filtra series que tengan al menos un volumen publicado de esta editorial.")
		@Nullable UUID publisherId,
		@Parameter(description = "Texto de búsqueda sobre el nombre de la serie (hasta 100 caracteres, sin distinguir mayúsculas ni tildes); en blanco se ignora.")
		@Size(max = 100, message = "q debe tener como máximo 100 caracteres") @Nullable String q) {

	public SeriesSearchCriteria toCriteria() {
		return new SeriesSearchCriteria(q, type, genreId, authorId, publisherId);
	}

}

package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Filtros y orden opcionales de los volúmenes de una serie (punto 3). */
@ParameterObject
public record SeriesVolumesRequest(
		@Parameter(description = "`true` deja solo volúmenes con stock disponible; `false` o ausente no filtra.")
		@Nullable Boolean available,
		@Parameter(description = "Orden por número de volumen: `volumeNumber` (o `volumeNumber,asc`) o `volumeNumber,desc`. Por defecto `volumeNumber,asc`.")
		@Pattern(regexp = "^volumeNumber(,(asc|desc))?$",
				message = "sort debe ser volumeNumber, opcionalmente seguido de ,asc o ,desc")
		@Nullable String sort) {

	public SeriesVolumesRequest(@Nullable Boolean available, @Nullable String sort) {
		this.available = available;
		this.sort = sort == null || sort.isBlank() ? null : sort;
	}

	public boolean isDefault() {
		return !Boolean.TRUE.equals(this.available)
				&& (this.sort == null || "volumeNumber".equals(this.sort) || "volumeNumber,asc".equals(this.sort));
	}

	public Pageable toPageable(PageParams params) {
		Sort.Direction direction = "volumeNumber,desc".equals(this.sort) ? Sort.Direction.DESC : Sort.Direction.ASC;
		return PageRequest.of(params.page(), params.size(), Sort.by(direction, "volumeNumber", "id"));
	}

}

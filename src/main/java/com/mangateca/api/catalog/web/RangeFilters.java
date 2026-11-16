package com.mangateca.api.catalog.web;

import java.time.LocalDate;

import org.jspecify.annotations.Nullable;

/** Filtros de rango que comparten el listado y los recuentos; los validadores de rango se escriben una sola vez. */
public interface RangeFilters {

	@Nullable Long minPrice();

	@Nullable Long maxPrice();

	@Nullable LocalDate publishedFrom();

	@Nullable LocalDate publishedTo();

}

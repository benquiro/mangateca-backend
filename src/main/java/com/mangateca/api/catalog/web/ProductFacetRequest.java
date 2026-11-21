package com.mangateca.api.catalog.web;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductType;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Filtros del listado de productos para los recuentos: los mismos, sin {@code page}, {@code size} ni {@code sort}. */
@ParameterObject
@ValidPriceRange
@ValidPublicationRange
public record ProductFacetRequest(
		@Parameter(description = "Texto literal de búsqueda, de hasta 100 caracteres; en blanco se ignora. Misma semántica que en `listProducts`.") @Size(max = 100, message = "q debe tener como máximo 100 caracteres") @Nullable String q,
		@Parameter(description = ProductSearchRequest.FILTER_DESCRIPTION) @Size(max = ProductSearchRequest.MAX_FILTER_VALUES, message = "type admite como máximo 20 valores") @Nullable List<ProductType> type,
		@Parameter(description = ProductSearchRequest.FILTER_DESCRIPTION) @Size(max = ProductSearchRequest.MAX_FILTER_VALUES, message = "genreId admite como máximo 20 valores") @Nullable List<UUID> genreId,
		@Parameter(description = ProductSearchRequest.FILTER_DESCRIPTION) @Size(max = ProductSearchRequest.MAX_FILTER_VALUES, message = "authorId admite como máximo 20 valores") @Nullable List<UUID> authorId,
		@Parameter(description = ProductSearchRequest.FILTER_DESCRIPTION) @Size(max = ProductSearchRequest.MAX_FILTER_VALUES, message = "publisherId admite como máximo 20 valores") @Nullable List<UUID> publisherId,
		@Parameter(description = ProductSearchRequest.FILTER_DESCRIPTION) @Size(max = ProductSearchRequest.MAX_FILTER_VALUES, message = "seriesId admite como máximo 20 valores") @Nullable List<UUID> seriesId,
		@Positive(message = "minPrice debe ser mayor que 0") @Nullable Long minPrice,
		@Positive(message = "maxPrice debe ser mayor que 0") @Nullable Long maxPrice,
		@Parameter(description = "Fecha de publicación mínima, inclusiva (ISO `yyyy-MM-dd`); no puede ser posterior a `publishedTo`.") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate publishedFrom,
		@Parameter(description = "Fecha de publicación máxima, inclusiva (ISO `yyyy-MM-dd`).") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate publishedTo,
		@Parameter(description = "`true` cuenta solo productos con stock; `false` o ausente no filtra.") @Nullable Boolean available,
		@Parameter(description = "`true` cuenta solo productos con una oferta vigente; `false` o ausente no filtra.") @Nullable Boolean onSale)
		implements RangeFilters {

	public ProductSearchCriteria toCriteria() {
		String text = q == null ? null : q.strip();
		return new ProductSearchCriteria(text == null || text.isEmpty() ? null : text, asSet(type), asSet(genreId),
				asSet(authorId), asSet(publisherId), asSet(seriesId), minPrice == null ? null : Money.clp(minPrice),
				maxPrice == null ? null : Money.clp(maxPrice), publishedFrom, publishedTo, available, null, onSale, null);
	}

	private static <T> @Nullable Set<T> asSet(@Nullable List<T> values) {
		return values == null ? null : new LinkedHashSet<>(values);
	}

}

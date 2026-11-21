package com.mangateca.api.review.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Parámetros de la lista pública de reseñas; el orden admite solo una lista blanca y siempre desempata. */
@ParameterObject
public record ProductReviewSearchRequest(
		@Min(value = 0, message = "page debe ser mayor o igual que 0")
		@Max(value = PageParams.MAX_PAGE, message = "page debe ser menor o igual que 500") Integer page,
		@Min(value = 1, message = "size debe ser mayor o igual que 1")
		@Max(value = PageParams.MAX_SIZE, message = "size debe ser menor o igual que 100") Integer size,
		@Schema(allowableValues = { "createdAt,desc", "rating,desc", "rating,asc" }, defaultValue = "createdAt,desc") @Pattern(
				regexp = "^(createdAt,desc|rating,desc|rating,asc)$",
				message = "sort debe ser createdAt,desc, rating,desc o rating,asc") String sort,
		@Schema(minimum = "1", maximum = "5", description = "Solo las reseñas con esa cantidad de estrellas.") @Min(value = 1,
				message = "rating debe estar entre 1 y 5") @Max(value = 5,
						message = "rating debe estar entre 1 y 5") @Nullable Integer rating) {

	private static final String DEFAULT_SORT = "createdAt,desc";

	public ProductReviewSearchRequest(@Nullable Integer page, @Nullable Integer size, @Nullable String sort,
			@Nullable Integer rating) {
		PageParams params = new PageParams(page, size);
		this.page = params.page();
		this.size = params.size();
		this.sort = sort == null || sort.isBlank() ? DEFAULT_SORT : sort;
		this.rating = rating;
	}

	/** Orden pedido más el desempate {@code createdAt DESC, id DESC}. */
	public Pageable toPageable() {
		Sort tieBreak = Sort.by(Sort.Direction.DESC, "createdAt", "id");
		Sort order = switch (sort) {
			case "rating,desc" -> Sort.by(Sort.Direction.DESC, "rating").and(tieBreak);
			case "rating,asc" -> Sort.by(Sort.Direction.ASC, "rating").and(tieBreak);
			default -> tieBreak;
		};
		return PageRequest.of(page, size, order);
	}

}

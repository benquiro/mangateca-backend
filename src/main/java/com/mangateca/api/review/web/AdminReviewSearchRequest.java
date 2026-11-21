package com.mangateca.api.review.web;

import com.mangateca.api.review.domain.ReviewStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Filtros y paginación del listado de moderación; siempre de la más reciente a la más antigua. */
@ParameterObject
public record AdminReviewSearchRequest(@Nullable UUID productId, @Nullable ReviewStatus status,
		@Schema(description = "Solo las reseñas de esta cuenta.") @Nullable UUID userId,
		@Schema(minimum = "1", maximum = "5") @Min(value = 1, message = "rating debe estar entre 1 y 5") @Max(value = 5,
				message = "rating debe estar entre 1 y 5") @Nullable Integer rating,
		@Min(value = 0, message = "page debe ser mayor o igual que 0")
		@Max(value = PageParams.MAX_PAGE, message = "page debe ser menor o igual que 500") Integer page,
		@Min(value = 1, message = "size debe ser mayor o igual que 1")
		@Max(value = PageParams.MAX_SIZE, message = "size debe ser menor o igual que 100") Integer size) {

	public AdminReviewSearchRequest(@Nullable UUID productId, @Nullable ReviewStatus status, @Nullable UUID userId,
			@Nullable Integer rating,
			@Nullable Integer page, @Nullable Integer size) {
		PageParams params = new PageParams(page, size);
		this.productId = productId;
		this.status = status;
		this.userId = userId;
		this.rating = rating;
		this.page = params.page();
		this.size = params.size();
	}

	public Pageable toPageable() {
		return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
	}

}

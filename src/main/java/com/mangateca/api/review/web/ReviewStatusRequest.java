package com.mangateca.api.review.web;

import com.mangateca.api.review.domain.ReviewStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/admin/reviews/{reviewId}/status}. El motivo se recorta antes de validar; en blanco
 * equivale a ausente.
 */
@ValidStatusChange
public record ReviewStatusRequest(
		@Schema(description = "HIDDEN oculta la reseña (exige `reason`); VISIBLE la vuelve a mostrar (prohíbe `reason`).") @NotNull @Nullable ReviewStatus status,
		@Schema(minLength = 1, maxLength = 500, description = "Obligatorio con HIDDEN; no se admite con VISIBLE. Se recorta antes de validar.") @Nullable String reason) {

	public ReviewStatusRequest {
		reason = CreateReviewRequest.normalized(reason);
	}

}

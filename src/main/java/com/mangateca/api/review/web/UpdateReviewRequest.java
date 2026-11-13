package com.mangateca.api.review.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code PUT /api/v1/users/me/reviews/{reviewId}}: reemplaza calificación y comentario. */
public record UpdateReviewRequest(
		@Schema(minimum = "1", maximum = "5", description = "Calificación en estrellas.") @NotNull @Min(1) @Max(5) @Nullable Integer rating,
		@Schema(maxLength = 2000, description = "Opcional. Se recorta antes de validar; ausente o en blanco borra el comentario anterior.") @Size(max = 2000,
				message = "el comentario admite como máximo 2000 caracteres") @Nullable String comment) {

	public UpdateReviewRequest {
		comment = CreateReviewRequest.normalized(comment);
	}

}

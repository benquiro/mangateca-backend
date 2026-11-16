package com.mangateca.api.review.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code POST /api/v1/users/me/reviews}. El autor sale del token, nunca del cuerpo. */
public record CreateReviewRequest(
		@Schema(description = "Producto recibido que se reseña.") @NotNull @Nullable UUID productId,
		@Schema(minimum = "1", maximum = "5", description = "Calificación en estrellas.") @NotNull @Min(1) @Max(5) @Nullable Integer rating,
		@Schema(maxLength = 100, description = "Opcional. Título de la reseña; se recorta antes de validar y en blanco equivale a ausente.") @Size(max = 100,
				message = "el título admite como máximo 100 caracteres") @Nullable String title,
		@Schema(maxLength = 2000, description = "Opcional. Se recorta antes de validar; en blanco equivale a ausente.") @Size(max = 2000,
				message = "el comentario admite como máximo 2000 caracteres") @Nullable String comment) {

	public CreateReviewRequest {
		title = normalized(title);
		comment = normalized(comment);
	}

	public CreateReviewRequest(@Nullable UUID productId, @Nullable Integer rating, @Nullable String comment) {
		this(productId, rating, null, comment);
	}

	static @Nullable String normalized(@Nullable String value) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		return stripped.isEmpty() ? null : stripped;
	}

}

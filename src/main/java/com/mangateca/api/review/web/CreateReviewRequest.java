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
		@Schema(maxLength = 2000, description = "Opcional. Se recorta antes de validar; en blanco equivale a ausente.") @Size(max = 2000,
				message = "el comentario admite como máximo 2000 caracteres") @Nullable String comment) {

	public CreateReviewRequest {
		comment = normalized(comment);
	}

	static @Nullable String normalized(@Nullable String value) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		return stripped.isEmpty() ? null : stripped;
	}

}

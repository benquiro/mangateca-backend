package com.mangateca.api.catalog.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Resumen de calificaciones del detalle de un producto. {@code distribution} siempre trae cinco elementos, de 5 a 1
 * estrellas; {@code average} se omite si no hay reseñas visibles.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RatingSummaryResponse(@Nullable BigDecimal average, long count, List<StarCount> distribution) {

	public record StarCount(int stars, long count) {

	}

}

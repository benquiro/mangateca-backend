package com.mangateca.api.catalog.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/** Resumen de calificaciones de una tarjeta de producto. {@code average} se omite si no hay reseñas visibles. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RatingOverviewResponse(@Nullable BigDecimal average, long count) {

}

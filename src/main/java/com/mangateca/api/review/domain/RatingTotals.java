package com.mangateca.api.review.domain;

/** Total de reseñas visibles de un producto y suma de sus estrellas (proyección del catálogo, research R1). */
public record RatingTotals(long count, long sum) {
}

package com.mangateca.api.review.domain;

import java.util.UUID;

/** Proyección del conteo de reseñas visibles de un producto con una calificación. */
public record RatingCountRow(UUID productId, int rating, long count) {

}

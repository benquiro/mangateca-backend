package com.mangateca.api.review.web;

import java.time.Instant;
import java.util.UUID;

/** Producto que el cliente puede reseñar. */
public record ReviewableProductResponse(UUID productId, String title, String coverUrl, Instant lastDeliveredAt) {

}

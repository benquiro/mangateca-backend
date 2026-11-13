package com.mangateca.api.review.application;

import java.time.Instant;
import java.util.UUID;

/** Producto publicado que el cliente recibió y aún no reseñó, con su entrega más reciente (FR-023). */
public record ReviewableProduct(UUID productId, String title, String coverUrl, Instant lastDeliveredAt) {

}

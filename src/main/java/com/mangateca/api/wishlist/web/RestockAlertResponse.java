package com.mangateca.api.wishlist.web;

import java.time.Instant;
import java.util.UUID;

/** Aviso de vuelta de stock con título, portada y disponibilidad actuales del producto. */
public record RestockAlertResponse(UUID id, UUID productId, String title, String coverUrl, boolean available,
		Instant createdAt, boolean read) {

}

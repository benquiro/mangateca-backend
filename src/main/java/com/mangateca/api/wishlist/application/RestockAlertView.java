package com.mangateca.api.wishlist.application;

import java.time.Instant;
import java.util.UUID;

/** Aviso de vuelta de stock con los datos actuales del producto. */
public record RestockAlertView(UUID id, UUID productId, String title, String coverUrl, boolean available,
		Instant createdAt, boolean read) {

}

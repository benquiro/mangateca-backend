package com.mangateca.api.wishlist.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Elemento de la lista con título, portada, precio y disponibilidad actuales; {@code price} ausente si no está publicado. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WishlistItemResponse(UUID productId, String title, String coverUrl, @Nullable Long price,
		boolean available, Instant addedAt) {

}

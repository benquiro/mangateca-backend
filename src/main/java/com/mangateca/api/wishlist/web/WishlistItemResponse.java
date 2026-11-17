package com.mangateca.api.wishlist.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Elemento de la lista con título, portada, precio y disponibilidad actuales; {@code price} ausente si no está publicado. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WishlistItemResponse(UUID productId, String title, String coverUrl, @Nullable Long price,
		boolean available, Instant addedAt,
		@Schema(description = "Oferta vigente del producto; ausente sin oferta o si el producto no está publicado. `price` ya es `salePrice`.") @Nullable Offer offer) {

	/** Oferta vigente: {@code salePrice} es el precio actual, {@code previousPrice} el anterior y {@code endsAt} el fin. */
	@Schema(name = "WishlistItemOffer")
	public record Offer(long salePrice, long previousPrice, Instant endsAt) {

	}

}

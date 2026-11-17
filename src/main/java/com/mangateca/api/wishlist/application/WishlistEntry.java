package com.mangateca.api.wishlist.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import com.mangateca.api.catalog.ProductSaleInfo;
import org.jspecify.annotations.Nullable;

/** Elemento de la lista con los datos actuales del producto; {@code price} ausente si no está publicado. */
public record WishlistEntry(UUID productId, String title, String coverUrl, @Nullable BigDecimal price,
		boolean available, Instant addedAt, ProductSaleInfo.@Nullable Offer offer) {

}

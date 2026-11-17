package com.mangateca.api.wishlist.web;

import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.wishlist.application.RestockAlertView;
import com.mangateca.api.wishlist.application.WishlistEntry;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;

/** Mapeo de las vistas de la lista de deseos y de los avisos a sus DTO. */
@Mapper(componentModel = "spring")
public interface WishlistMapper {

	WishlistItemResponse toResponse(WishlistEntry entry);

	WishlistItemResponse.Offer toResponse(ProductSaleInfo.Offer offer);

	RestockAlertResponse toResponse(RestockAlertView alert);

	/** Entero CLP, como el catálogo. */
	default @Nullable Long toLong(@Nullable BigDecimal amount) {
		return amount == null ? null : amount.longValueExact();
	}

}

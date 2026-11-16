package com.mangateca.api.catalog.application.query;

import java.util.List;

import org.jspecify.annotations.Nullable;

/** Colección publicada con sus productos publicados, en el orden fijado por el administrador. */
public record CollectionDetails(String slug, String title, @Nullable String description,
		@Nullable String imageUrl, int position, List<ProductCard> products) {

	public CollectionDetails {
		products = List.copyOf(products);
	}

}

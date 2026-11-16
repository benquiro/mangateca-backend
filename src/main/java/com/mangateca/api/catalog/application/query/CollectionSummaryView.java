package com.mangateca.api.catalog.application.query;

import org.jspecify.annotations.Nullable;

/** Vista inmutable de una colección publicada, sin productos (lo que guarda la caché). */
public record CollectionSummaryView(String slug, String title, @Nullable String description,
		@Nullable String imageUrl, int position) {

}

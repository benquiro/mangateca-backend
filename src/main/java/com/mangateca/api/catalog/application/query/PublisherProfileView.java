package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/** Vista inmutable de la ficha pública de una editorial. */
public record PublisherProfileView(UUID id, String name, @Nullable String description, @Nullable String imageUrl,
		long publishedTitleCount, List<TypeTitleCount> titlesByType) {

}

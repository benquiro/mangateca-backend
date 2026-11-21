package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/** Vista inmutable de la ficha pública de un autor. */
public record AuthorProfileView(UUID id, String name, @Nullable String biography, @Nullable String imageUrl,
		long publishedTitleCount, List<TypeTitleCount> titlesByType) {

}

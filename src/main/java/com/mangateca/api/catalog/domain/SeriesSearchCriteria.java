package com.mangateca.api.catalog.domain;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/** Criterios de filtrado público de series (punto 2). */
public record SeriesSearchCriteria(@Nullable String text, @Nullable ProductType type, @Nullable UUID genreId,
		@Nullable UUID authorId, @Nullable UUID publisherId) {

	public static final SeriesSearchCriteria EMPTY = new SeriesSearchCriteria(null, null, null, null, null);

	public SeriesSearchCriteria {
		String stripped = text == null ? null : text.strip();
		text = stripped == null || stripped.isEmpty() ? null : stripped;
	}

	public boolean isEmpty() {
		return text == null && type == null && genreId == null && authorId == null && publisherId == null;
	}

}

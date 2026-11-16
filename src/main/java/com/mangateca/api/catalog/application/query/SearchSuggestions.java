package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.UUID;

/** Sugerencias de búsqueda: hasta 5 títulos, autores y series. */
public record SearchSuggestions(List<Title> titles, List<NamedView> authors, List<NamedView> series) {

	public static final SearchSuggestions EMPTY = new SearchSuggestions(List.of(), List.of(), List.of());

	public SearchSuggestions {
		titles = List.copyOf(titles);
		authors = List.copyOf(authors);
		series = List.copyOf(series);
	}

	/** Título sugerido, con su portada. */
	public record Title(UUID id, String title, String coverUrl) {

	}

}

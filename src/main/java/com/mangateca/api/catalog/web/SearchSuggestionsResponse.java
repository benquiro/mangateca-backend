package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Sugerencias de búsqueda: hasta 5 de cada tipo")
public record SearchSuggestionsResponse(List<TitleSuggestion> titles, List<NamedResponse> authors,
		List<NamedResponse> series) {

	@Schema(description = "Título publicado sugerido")
	public record TitleSuggestion(UUID id, String title, String coverUrl) {

	}

}

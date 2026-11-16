package com.mangateca.api.catalog.application.query;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.domain.ProductSuggestionRepository;
import com.mangateca.api.catalog.domain.SuggestionQuery;

/** Sugerencias de búsqueda (FR-007). Sin caché: tres consultas indexadas con {@code LIMIT 5} (R7). */
@Service
@Transactional(readOnly = true)
public class SearchSuggestionService {

	private final ProductSuggestionRepository repository;

	public SearchSuggestionService(ProductSuggestionRepository repository) {
		this.repository = repository;
	}

	public SearchSuggestions suggest(@Nullable String text) {
		return SuggestionQuery.parse(text).map(this::load).orElse(SearchSuggestions.EMPTY);
	}

	private SearchSuggestions load(String query) {
		return new SearchSuggestions(
				this.repository.findTitles(query)
					.stream()
					.map(row -> new SearchSuggestions.Title(row.getId(), row.getTitle(), row.getCoverUrl()))
					.toList(),
				this.repository.findAuthors(query).stream().map(row -> new NamedView(row.getId(), row.getName())).toList(),
				this.repository.findSeries(query).stream().map(row -> new NamedView(row.getId(), row.getName())).toList());
	}

}

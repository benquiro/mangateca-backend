package com.mangateca.api.catalog.application.query;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.PublicationStatus;

/**
 * Productos relacionados (FR-008, R8): tres consultas acotadas en orden de prioridad (misma serie por volumen,
 * mismo autor, mismo género), deduplicadas aquí hasta {@value #MAX_RELATED}. Solo publicados y sin el propio
 * producto.
 */
@Service
@Transactional(readOnly = true)
public class RelatedProductService {

	public static final int MAX_RELATED = 12;

	private static final Limit LIMIT = Limit.of(MAX_RELATED);

	private final ProductRepository products;

	public RelatedProductService(ProductRepository products) {
		this.products = products;
	}

	/** Productos relacionados en orden de prioridad; 404 si el producto no existe o no está publicado. */
	public List<Product> related(UUID id) {
		Product product = this.products.findWithDetailsByIdAndStatus(id, PublicationStatus.PUBLISHED)
			.orElseThrow(CatalogNotFoundException::new);
		Set<UUID> ids = new LinkedHashSet<>();
		if (product.getSeries() != null) {
			fill(ids, this.products.findRelatedIdsBySeries(product.getSeries().getId(), id, LIMIT));
		}
		if (ids.size() < MAX_RELATED && !product.getAuthors().isEmpty()) {
			Collection<UUID> authors = product.getAuthors().stream().map(Author::getId).toList();
			fill(ids, this.products.findRelatedIdsByAuthors(authors, id, LIMIT));
		}
		if (ids.size() < MAX_RELATED && !product.getGenres().isEmpty()) {
			Collection<UUID> genres = product.getGenres().stream().map(Genre::getId).toList();
			fill(ids, this.products.findRelatedIdsByGenres(genres, id, LIMIT));
		}
		if (ids.isEmpty()) {
			return List.of();
		}
		Map<UUID, Product> loaded = this.products.findAllByIdIn(ids)
			.stream()
			.collect(Collectors.toMap(Product::getId, Function.identity()));
		return ids.stream().map(loaded::get).toList();
	}

	private static void fill(Set<UUID> ids, List<UUID> candidates) {
		for (UUID candidate : candidates) {
			if (ids.size() >= MAX_RELATED) {
				return;
			}
			ids.add(candidate);
		}
	}

}

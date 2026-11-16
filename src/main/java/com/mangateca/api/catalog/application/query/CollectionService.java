package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Collection;
import com.mangateca.api.catalog.domain.CollectionProductRepository;
import com.mangateca.api.catalog.domain.CollectionRepository;
import com.mangateca.api.catalog.domain.CollectionStatus;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;

/**
 * Lectura pública de colecciones (FR-016): solo las publicadas y, en cada una, solo los productos publicados, en el
 * orden fijado. Los productos retirados no se borran de la colección, solo se filtran al leer.
 */
@Service
@Transactional(readOnly = true)
public class CollectionService {

	private final CollectionRepository collections;

	private final CollectionProductRepository collectionProducts;

	private final ProductRepository products;

	private final CatalogViewMapper views;

	public CollectionService(CollectionRepository collections, CollectionProductRepository collectionProducts,
			ProductRepository products, CatalogViewMapper views) {
		this.collections = collections;
		this.collectionProducts = collectionProducts;
		this.products = products;
		this.views = views;
	}

	/** Página de colecciones publicadas por posición y slug; ignora cualquier orden del {@code Pageable}. */
	public Page<Collection> published(Pageable pageable) {
		return this.collections.findPublished(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
	}

	public static CollectionSummaryView summary(Collection collection) {
		return new CollectionSummaryView(collection.getSlug(), collection.getTitle(), collection.getDescription(),
				collection.getImageUrl(), collection.getPosition());
	}

	/** Colección publicada por slug con sus productos publicados; 404 si no existe o no está publicada. */
	public CollectionDetails detail(String slug) {
		Collection collection = this.collections.findBySlugAndStatus(slug, CollectionStatus.PUBLISHED)
			.orElseThrow(CatalogNotFoundException::new);
		List<UUID> ids = this.collectionProducts.findPublishedProductIdsInOrder(collection.getId());
		Map<UUID, Product> byId = ids.isEmpty() ? Map.of()
				: this.products.findAllByIdIn(ids).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
		List<ProductCard> cards = ids.stream().map(byId::get).map(this.views::toCard).toList();
		return new CollectionDetails(collection.getSlug(), collection.getTitle(), collection.getDescription(),
				collection.getImageUrl(), collection.getPosition(), cards);
	}

}

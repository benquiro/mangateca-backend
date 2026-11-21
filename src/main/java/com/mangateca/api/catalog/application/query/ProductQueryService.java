package com.mangateca.api.catalog.application.query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductSpecifications;
import com.mangateca.api.catalog.domain.ProductTextSearch;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.SearchText;
import com.mangateca.api.catalog.domain.SeriesRepository;

/**
 * Consultas de lectura del catálogo. La paginación se resuelve en BD sobre IDs y después se cargan las entidades.
 */
@Service
@Transactional(readOnly = true)
public class ProductQueryService {

	private final ProductRepository productRepository;

	private final SeriesRepository seriesRepository;

	public ProductQueryService(ProductRepository productRepository, SeriesRepository seriesRepository) {
		this.productRepository = productRepository;
		this.seriesRepository = seriesRepository;
	}

	/**
	 * Busca productos publicados. En el catálogo público, la clave {@code createdAt} ordena por la fecha de primera
	 * publicación (FR-015).
	 */
	public Page<Product> search(ProductSearchCriteria criteria, Pageable pageable) {
		Pageable effectivePageable = publicSort(pageable);
		Instant at = criteria.at() != null ? criteria.at() : Instant.now();
		Sort.Order priceOrder = effectivePageable.getSort().getOrderFor("price");
		if (priceOrder != null) {
			// El orden por precio usa el precio efectivo (oferta vigente), que solo se puede ordenar en la consulta.
			effectivePageable = PageRequest.of(effectivePageable.getPageNumber(), effectivePageable.getPageSize());
		}
		Specification<Product> spec = ProductSpecifications.from(criteria);
		Optional<SearchText> searchText = SearchText.parse(criteria.text());
		boolean ranked = criteria.ranking() != null;
		boolean unsorted = effectivePageable.getSort().isUnsorted() && !ranked && priceOrder == null;
		if (ranked) {
			spec = spec.and(ProductSpecifications.rankedBy(criteria.ranking()));
		}
		else if (priceOrder != null) {
			spec = spec.and(ProductSpecifications.orderedByEffectivePrice(priceOrder.isDescending(), at));
		}
		if (searchText.isPresent() && unsorted) {
			spec = spec.and(ProductTextSearch.orderedByRelevance(searchText.get()));
		}
		Page<Product> page = productRepository.findPage(spec, effectivePageable);
		if (page.getTotalElements() == 0 && searchText.isPresent()
				&& ProductTextSearch.supportsFuzzyFallback(searchText.get())) {
			productRepository.useFuzzyPrefilterThreshold();
			Specification<Product> fallback = ProductSpecifications.from(criteria.withoutText())
				.and(ProductTextSearch.resembles(searchText.get()));
			if (ranked) {
				fallback = fallback.and(ProductSpecifications.rankedBy(criteria.ranking()));
			}
			else if (priceOrder != null) {
				fallback = fallback.and(ProductSpecifications.orderedByEffectivePrice(priceOrder.isDescending(), at));
			}
			else if (unsorted) {
				fallback = fallback.and(ProductTextSearch.orderedBySimilarity(searchText.get()));
			}
			return productRepository.findPage(fallback, effectivePageable);
		}
		return page;
	}

	private static Pageable publicSort(Pageable pageable) {
		List<Sort.Order> orders = pageable.getSort()
			.stream()
			.map(o -> "createdAt".equals(o.getProperty()) ? o.withProperty("firstPublishedAt") : o)
			.toList();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
	}

	public Product detail(UUID id) {
		return productRepository.findWithDetailsByIdAndStatus(id, PublicationStatus.PUBLISHED)
			.orElseThrow(CatalogNotFoundException::new);
	}

	/** Tomos publicados de la serie. */
	public long publishedVolumeCount(UUID seriesId) {
		return productRepository.countBySeriesIdAndStatus(seriesId, PublicationStatus.PUBLISHED);
	}

	public Page<Product> volumes(UUID seriesId, Pageable pageable) {
		return volumes(seriesId, null, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
	}

	public Page<Product> volumes(UUID seriesId, @org.jspecify.annotations.Nullable Boolean available, Pageable pageable) {
		seriesRepository.findVisibleById(seriesId).orElseThrow(CatalogNotFoundException::new);
		Sort.Order volumeOrder = pageable.getSort().getOrderFor("volumeNumber");
		Sort.Direction direction = volumeOrder != null ? volumeOrder.getDirection() : Sort.Direction.ASC;
		Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(direction, "volumeNumber", "id"));
		ProductSearchCriteria criteria = new ProductSearchCriteria(null, null, null, null, null,
				ProductSearchCriteria.one(seriesId), null, null, null, null, available, null, null, null);
		return search(criteria, ordered);
	}

}

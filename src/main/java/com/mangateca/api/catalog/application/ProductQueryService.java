package com.mangateca.api.catalog.application;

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
		Specification<Product> spec = ProductSpecifications.from(criteria);
		Optional<SearchText> searchText = SearchText.parse(criteria.text());
		if (searchText.isPresent() && effectivePageable.getSort().isUnsorted()) {
			spec = spec.and(ProductTextSearch.orderedByRelevance(searchText.get()));
		}
		return productRepository.findPage(spec, effectivePageable);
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

	public Page<Product> volumes(UUID seriesId, Pageable pageable) {
		seriesRepository.findVisibleById(seriesId).orElseThrow(CatalogNotFoundException::new);
		Pageable fixed = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(Sort.Direction.ASC, "volumeNumber", "id"));
		ProductSearchCriteria criteria = new ProductSearchCriteria(null, null, null, null, null, seriesId, null, null);
		return search(criteria, fixed);
	}

}

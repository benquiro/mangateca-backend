package com.mangateca.api.catalog.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.ProductRatings;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductSpecifications;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.SeriesRepository;

/**
 * Consultas de lectura del catálogo. La paginación se resuelve en BD sobre IDs y después se cargan las entidades.
 */
@Service
@Transactional(readOnly = true)
public class ProductQueryService {

	private final ProductRepository productRepository;

	private final SeriesRepository seriesRepository;

	private final ProductRatings productRatings;

	public ProductQueryService(ProductRepository productRepository, SeriesRepository seriesRepository,
			ProductRatings productRatings) {
		this.productRepository = productRepository;
		this.seriesRepository = seriesRepository;
		this.productRatings = productRatings;
	}

	/**
	 * Busca productos publicados. En el catálogo público, la clave {@code createdAt} ordena por la fecha de primera
	 * publicación (FR-015).
	 */
	public Page<Product> search(ProductSearchCriteria criteria, Pageable pageable) {
		return productRepository.findPage(ProductSpecifications.from(criteria), publicSort(pageable));
	}

	private static Pageable publicSort(Pageable pageable) {
		List<Sort.Order> orders = pageable.getSort()
			.stream()
			.map(o -> "createdAt".equals(o.getProperty()) ? o.withProperty("firstPublishedAt") : o)
			.toList();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
	}

	/**
	 * Resumen de calificaciones de los productos dados, en una consulta; un producto sin reseñas visibles no aparece en
	 * el mapa (feature 023).
	 */
	public Map<UUID, ProductRating> ratingsOf(Collection<UUID> productIds) {
		return productRatings.findByProductIds(productIds);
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

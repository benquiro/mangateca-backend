package com.mangateca.api.catalog.application.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductSpecifications;
import com.mangateca.api.catalog.domain.ProductTextSearch;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.SearchText;
import com.mangateca.api.catalog.domain.Series;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Root;

/**
 * Recuentos del catálogo por género, autor, editorial y serie (research R6, FR-006). Cinco consultas Criteria sobre
 * las mismas {@link ProductSpecifications} que el listado: el total con todos los filtros, y cada grupo con todos
 * menos el suyo, de modo que cada opción cuenta como si se eligiera ella. Solo productos publicados; los grupos sin
 * productos no aparecen.
 */
@Service
@Transactional(readOnly = true)
public class ProductFacetService {

	/** Tope de opciones por grupo (principio IV): las más numerosas, luego por nombre e id. */
	public static final int MAX_OPTIONS = 50;

	private final EntityManager entityManager;

	private final ProductRepository productRepository;

	public ProductFacetService(EntityManager entityManager, ProductRepository productRepository) {
		this.entityManager = entityManager;
		this.productRepository = productRepository;
	}

	public ProductFacets facets(ProductSearchCriteria criteria) {
		Function<ProductSearchCriteria, Specification<Product>> spec = ProductSpecifications::from;
		long total = count(spec.apply(criteria));
		Optional<SearchText> text = SearchText.parse(criteria.text());
		if (total == 0 && text.isPresent() && ProductTextSearch.supportsFuzzyFallback(text.get())) {
			// Mismo respaldo difuso que el listado, para que total y totalElements sigan coincidiendo.
			this.productRepository.useFuzzyPrefilterThreshold();
			spec = scoped -> ProductSpecifications.from(scoped.withoutText())
				.and(ProductTextSearch.resembles(text.get()));
			total = count(spec.apply(criteria));
		}
		return new ProductFacets(total,
				group("genres", Genre.class, spec.apply(criteria.withoutGenre()), criteria.genreId(), total),
				group("authors", Author.class, spec.apply(criteria.withoutAuthor()), criteria.authorId(), total),
				publishers(spec.apply(criteria.withoutPublisher()), criteria.publisherId(), total),
				series(spec.apply(criteria.withoutSeries()), criteria.seriesId(), total));
	}

	private long count(Specification<Product> spec) {
		CriteriaBuilder cb = this.entityManager.getCriteriaBuilder();
		CriteriaQuery<Long> query = cb.createQuery(Long.class);
		Root<Product> root = query.from(Product.class);
		query.select(cb.count(root)).where(spec.toPredicate(root, query, cb));
		return this.entityManager.createQuery(query).getSingleResult();
	}

	private <T> List<FacetCount> group(String attribute, Class<T> type, Specification<Product> spec,
			@Nullable UUID active, long total) {
		return grouped(root -> root.<Product, T>join(attribute), spec, active, total, type);
	}

	private List<FacetCount> publishers(Specification<Product> spec, @Nullable UUID active, long total) {
		return grouped(root -> root.<Product, Publisher>join("publisher"), spec, active, total, Publisher.class);
	}

	private List<FacetCount> series(Specification<Product> spec, @Nullable UUID active, long total) {
		return grouped(root -> root.<Product, Series>join("series"), spec, active, total, Series.class);
	}

	private <T> List<FacetCount> grouped(Function<Root<Product>, Join<Product, T>> joiner,
			Specification<Product> spec, @Nullable UUID active, long total, Class<T> type) {
		CriteriaBuilder cb = this.entityManager.getCriteriaBuilder();
		CriteriaQuery<Tuple> query = cb.createTupleQuery();
		Root<Product> root = query.from(Product.class);
		Join<Product, T> option = joiner.apply(root);
		Expression<Long> count = cb.count(root);
		query.select(cb.tuple(option.get("id").alias("id"), option.get("name").alias("name"), count.alias("count")))
			.where(spec.toPredicate(root, query, cb))
			.groupBy(option.get("id"), option.get("name"))
			.orderBy(cb.desc(count), cb.asc(option.get("name")), cb.asc(option.get("id")));
		List<FacetCount> options = new ArrayList<>(this.entityManager.createQuery(query)
			.setMaxResults(MAX_OPTIONS)
			.getResultList()
			.stream()
			.map(row -> new FacetCount(row.get("id", UUID.class), row.get("name", String.class),
					row.get("count", Long.class)))
			.toList());
		return withActive(options, type, active, total);
	}

	/**
	 * Si el filtro del grupo está activo y su opción no entró entre las primeras, ocupa el último puesto. Contada con
	 * todos los filtros menos el suyo y con él fijado, su recuento es exactamente el total.
	 */
	private <T> List<FacetCount> withActive(List<FacetCount> options, Class<T> type, @Nullable UUID active,
			long total) {
		if (active == null || total == 0 || options.stream().anyMatch(option -> option.id().equals(active))) {
			return options;
		}
		T entity = this.entityManager.find(type, active);
		if (entity == null) {
			return options;
		}
		FacetCount activeOption = new FacetCount(active, nameOf(entity), total);
		if (options.size() >= MAX_OPTIONS) {
			options.set(options.size() - 1, activeOption);
		}
		else {
			options.add(activeOption);
		}
		return options;
	}

	private static String nameOf(Object entity) {
		return switch (entity) {
			case Genre genre -> genre.getName();
			case Author author -> author.getName();
			case Publisher publisher -> publisher.getName();
			case Series series -> series.getName();
			default -> throw new IllegalArgumentException("Clasificación desconocida: " + entity.getClass());
		};
	}

}

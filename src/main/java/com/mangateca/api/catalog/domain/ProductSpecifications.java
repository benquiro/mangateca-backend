package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.Set;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Especificaciones de consulta del catálogo público. Sin {@code join} ni {@code distinct} en la consulta principal:
 * los filtros por colecciones usan subconsultas {@code EXISTS}.
 */
public final class ProductSpecifications {

	private ProductSpecifications() {
	}

	public static Specification<Product> published() {
		return (root, query, cb) -> cb.equal(root.get("status"), PublicationStatus.PUBLISHED);
	}

	/** Un valor filtra por igualdad (la misma sentencia de siempre); varios, por pertenencia. Vacío no filtra. */
	private static <T> Predicate anyOf(CriteriaBuilder cb, Expression<T> path, Set<T> values) {
		return values.size() == 1 ? cb.equal(path, values.iterator().next()) : path.in(values);
	}

	public static Specification<Product> hasType(Set<ProductType> types) {
		if (types.isEmpty()) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> anyOf(cb, root.<ProductType>get("type"), types);
	}

	public static Specification<Product> hasPublisher(Set<UUID> publisherIds) {
		if (publisherIds.isEmpty()) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> anyOf(cb, root.get("publisher").<UUID>get("id"), publisherIds);
	}

	public static Specification<Product> hasSeries(Set<UUID> seriesIds) {
		if (seriesIds.isEmpty()) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> anyOf(cb, root.get("series").<UUID>get("id"), seriesIds);
	}

	/** Rango sobre el precio efectivo en {@code at} (la oferta vigente si la hay, si no el precio normal). */
	public static Specification<Product> priceBetween(@Nullable Money min, @Nullable Money max, Instant at) {
		return minPrice(min, at).and(maxPrice(max, at));
	}

	public static Specification<Product> hasAuthor(Set<UUID> authorIds) {
		if (authorIds.isEmpty()) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<Product> correlated = sub.correlate(root);
			var author = correlated.join("authors");
			sub.select(cb.literal(1)).where(anyOf(cb, author.<UUID>get("id"), authorIds));
			return cb.exists(sub);
		};
	}

	public static Specification<Product> hasGenre(Set<UUID> genreIds) {
		if (genreIds.isEmpty()) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<Product> correlated = sub.correlate(root);
			var genre = correlated.join("genres");
			sub.select(cb.literal(1)).where(anyOf(cb, genre.<UUID>get("id"), genreIds));
			return cb.exists(sub);
		};
	}

	/**
	 * Coincidencia de texto delegada en {@link ProductTextSearch}.
	 */
	public static Specification<Product> matchesText(@Nullable String text) {
		return SearchText.parse(text).map(ProductTextSearch::matches).orElseGet(Specification::unrestricted);
	}

	public static Specification<Product> hasStatus(@Nullable PublicationStatus status) {
		if (status == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.equal(root.get("status"), status);
	}

	/** Catálogo público: solo productos publicados que cumplen los filtros. */
	public static Specification<Product> from(ProductSearchCriteria criteria) {
		return published().and(matching(criteria));
	}

	/** Fecha de publicación dentro del rango, extremos inclusivos; un extremo ausente no limita ese lado. */
	public static Specification<Product> publishedBetween(@Nullable LocalDate from, @Nullable LocalDate to) {
		Specification<Product> spec = Specification.unrestricted();
		if (from != null) {
			spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.<LocalDate>get("publicationDate"), from));
		}
		if (to != null) {
			spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.<LocalDate>get("publicationDate"), to));
		}
		return spec;
	}

	/** Con {@code true}, solo productos con stock según la proyección; {@code false} o ausente no filtra (FR-004). */
	public static Specification<Product> available(@Nullable Boolean available) {
		if (!Boolean.TRUE.equals(available)) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<ProductMetric> metric = sub.from(ProductMetric.class);
			sub.select(cb.literal(1))
				.where(cb.equal(metric.get("productId"), root.get("id")), cb.isTrue(metric.get("inStock")));
			return cb.exists(sub);
		};
	}

	/**
	 * Orden por métricas (research R2, R3). Une la proyección con un entity join izquierdo, así los productos sin fila
	 * quedan al final en vez de excluirse, y aplica el {@code ORDER BY} solo fuera de la consulta de conteo.
	 */
	public static Specification<Product> rankedBy(@Nullable ProductRanking ranking) {
		if (ranking == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Class<?> resultType = query.getResultType();
			if (resultType == Long.class || resultType == long.class) {
				return null;
			}
			Join<Product, ProductMetric> metric = root.join(ProductMetric.class, JoinType.LEFT);
			metric.on(cb.equal(metric.get("productId"), root.get("id")));
			if (ranking == ProductRanking.BEST_SELLING) {
				Expression<Integer> sold = cb.coalesce(metric.<Integer>get("unitsSold30d"), 0);
				query.orderBy(cb.desc(sold), cb.desc(root.get("firstPublishedAt")), cb.asc(root.get("id")));
				return null;
			}
			Expression<Integer> count = cb.coalesce(metric.<Integer>get("ratingCount"), 0);
			Expression<Integer> enough = cb.<Integer>selectCase().when(cb.ge(count, 3), 1).otherwise(0);
			Expression<BigDecimal> average = cb.coalesce(
					cb.function("round", BigDecimal.class,
							cb.quot(cb.toBigDecimal(cb.coalesce(metric.<Integer>get("ratingSum"), 0)),
									cb.toBigDecimal(cb.nullif(count, 0))),
							cb.literal(1)),
					BigDecimal.ZERO);
			query.orderBy(cb.desc(enough), cb.desc(average), cb.desc(root.get("firstPublishedAt")),
					cb.asc(root.get("id")));
			return null;
		};
	}

	/** Filtros de búsqueda (texto, tipo, género, autor, editorial, serie, precio, publicación y stock), sin estado. */
	public static Specification<Product> matching(ProductSearchCriteria criteria) {
		Instant at = criteria.at() != null ? criteria.at() : Instant.now();
		return Specification.<Product>unrestricted()
			.and(matchesText(criteria.text()))
			.and(hasType(criteria.types()))
			.and(hasGenre(criteria.genreIds()))
			.and(hasAuthor(criteria.authorIds()))
			.and(hasPublisher(criteria.publisherIds()))
			.and(hasSeries(criteria.seriesIds()))
			.and(priceBetween(criteria.minPrice(), criteria.maxPrice(), at))
			.and(onSale(criteria.onSale(), at))
			.and(publishedBetween(criteria.publishedFrom(), criteria.publishedTo()))
			.and(available(criteria.available()));
	}

	private static Specification<Product> minPrice(@Nullable Money min, Instant at) {
		if (min == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.greaterThanOrEqualTo(effectivePrice(root, query, cb, at), min);
	}

	private static Specification<Product> maxPrice(@Nullable Money max, Instant at) {
		if (max == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.lessThanOrEqualTo(effectivePrice(root, query, cb, at), max);
	}

	/** Con {@code true}, solo productos con una oferta vigente en {@code at}; {@code false} o ausente no filtra. */
	public static Specification<Product> onSale(@Nullable Boolean onSale, Instant at) {
		if (!Boolean.TRUE.equals(onSale)) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<ProductOffer> offer = sub.from(ProductOffer.class);
			sub.select(cb.literal(1)).where(activeAt(offer, cb, root, at));
			return cb.exists(sub);
		};
	}

	/** Ordena por el precio efectivo en {@code at}, con el id como desempate, fuera de la consulta de conteo. */
	public static Specification<Product> orderedByEffectivePrice(boolean descending, Instant at) {
		return (root, query, cb) -> {
			Class<?> resultType = query.getResultType();
			if (resultType == Long.class || resultType == long.class) {
				return null;
			}
			Expression<Money> price = effectivePrice(root, query, cb, at);
			query.orderBy(descending ? cb.desc(price) : cb.asc(price),
					descending ? cb.desc(root.get("id")) : cb.asc(root.get("id")));
			return null;
		};
	}

	/** Ordena por la cantidad de stock en {@code product_metrics}, con el id como desempate, fuera del conteo (punto 7). */
	public static Specification<Product> orderedByStock(boolean descending) {
		return (root, query, cb) -> {
			Class<?> resultType = query.getResultType();
			if (resultType == Long.class || resultType == long.class) {
				return null;
			}
			Join<Product, ProductMetric> metric = root.join(ProductMetric.class, JoinType.LEFT);
			metric.on(cb.equal(metric.get("productId"), root.get("id")));
			Expression<Integer> stock = cb.coalesce(metric.<Integer>get("stockQuantity"), 0);
			query.orderBy(descending ? cb.desc(stock) : cb.asc(stock),
					descending ? cb.desc(root.get("id")) : cb.asc(root.get("id")));
			return null;
		};
	}

	private static Expression<Money> effectivePrice(Root<Product> root, CriteriaQuery<?> query, CriteriaBuilder cb,
			Instant at) {
		Subquery<Money> sub = query.subquery(Money.class);
		Root<ProductOffer> offer = sub.from(ProductOffer.class);
		sub.select(offer.<Money>get("salePrice")).where(activeAt(offer, cb, root, at));
		return cb.coalesce(sub, root.<Money>get("price"));
	}

	private static Predicate[] activeAt(Root<ProductOffer> offer, CriteriaBuilder cb, Root<Product> root,
			Instant at) {
		return new Predicate[] { cb.equal(offer.get("productId"), root.get("id")),
				cb.lessThanOrEqualTo(offer.<Instant>get("startsAt"), at),
				cb.greaterThan(offer.<Instant>get("endsAt"), at) };
	}

}

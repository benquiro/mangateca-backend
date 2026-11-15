package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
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

	public static Specification<Product> hasType(@Nullable ProductType type) {
		if (type == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.equal(root.get("type"), type);
	}

	public static Specification<Product> hasPublisher(@Nullable UUID publisherId) {
		if (publisherId == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.equal(root.get("publisher").get("id"), publisherId);
	}

	public static Specification<Product> hasSeries(@Nullable UUID seriesId) {
		if (seriesId == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.equal(root.get("series").get("id"), seriesId);
	}

	public static Specification<Product> priceBetween(@Nullable Money min, @Nullable Money max) {
		return minPrice(min).and(maxPrice(max));
	}

	public static Specification<Product> hasAuthor(@Nullable UUID authorId) {
		if (authorId == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<Product> correlated = sub.correlate(root);
			var author = correlated.join("authors");
			sub.select(cb.literal(1)).where(cb.equal(author.get("id"), authorId));
			return cb.exists(sub);
		};
	}

	public static Specification<Product> hasGenre(@Nullable UUID genreId) {
		if (genreId == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<Product> correlated = sub.correlate(root);
			var genre = correlated.join("genres");
			sub.select(cb.literal(1)).where(cb.equal(genre.get("id"), genreId));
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

	/** Filtros de búsqueda (texto, tipo, género, autor, editorial, serie y precio), sin condición de estado. */
	public static Specification<Product> matching(ProductSearchCriteria criteria) {
		return Specification.<Product>unrestricted()
			.and(matchesText(criteria.text()))
			.and(hasType(criteria.type()))
			.and(hasGenre(criteria.genreId()))
			.and(hasAuthor(criteria.authorId()))
			.and(hasPublisher(criteria.publisherId()))
			.and(hasSeries(criteria.seriesId()))
			.and(priceBetween(criteria.minPrice(), criteria.maxPrice()));
	}

	private static Specification<Product> minPrice(@Nullable Money min) {
		if (min == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.greaterThanOrEqualTo(root.<Money>get("price"), min);
	}

	private static Specification<Product> maxPrice(@Nullable Money max) {
		if (max == null) {
			return Specification.unrestricted();
		}
		return (root, query, cb) -> cb.lessThanOrEqualTo(root.<Money>get("price"), max);
	}

}

package com.mangateca.api.catalog.domain;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/** Especificaciones de consulta de series y clasificaciones por nombre y filtros de sus volúmenes publicados. */
public final class SeriesSpecifications {

	private SeriesSpecifications() {
	}

	/** Series visibles públicamente (con al menos un volumen publicado que cumpla los filtros) y cuyo nombre coincida con {@code q}. */
	public static Specification<Series> visibleMatching(SeriesSearchCriteria criteria) {
		return (root, query, cb) -> {
			List<Predicate> predicates = new ArrayList<>();
			if (criteria.text() != null) {
				predicates.add(nameMatches(cb, root.get("name"), criteria.text()));
			}
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<Product> product = sub.from(Product.class);
			List<Predicate> subPredicates = new ArrayList<>();
			subPredicates.add(cb.equal(product.get("series"), root));
			subPredicates.add(cb.equal(product.get("status"), PublicationStatus.PUBLISHED));
			if (criteria.type() != null) {
				subPredicates.add(cb.equal(product.get("type"), criteria.type()));
			}
			if (criteria.publisherId() != null) {
				subPredicates.add(cb.equal(product.get("publisher").get("id"), criteria.publisherId()));
			}
			if (criteria.authorId() != null) {
				var author = product.join("authors");
				subPredicates.add(cb.equal(author.get("id"), criteria.authorId()));
			}
			if (criteria.genreId() != null) {
				var genre = product.join("genres");
				subPredicates.add(cb.equal(genre.get("id"), criteria.genreId()));
			}
			sub.select(cb.literal(1)).where(subPredicates.toArray(new Predicate[0]));
			predicates.add(cb.exists(sub));
			return cb.and(predicates.toArray(new Predicate[0]));
		};
	}

	/** Filtro por nombre normalizado para clasificaciones y series en administración. */
	public static <T> Specification<T> nameContains(@Nullable String queryText) {
		if (queryText == null || queryText.isBlank()) {
			return Specification.unrestricted();
		}
		String stripped = queryText.strip();
		return (root, query, cb) -> nameMatches(cb, root.get("name"), stripped);
	}

	private static Predicate nameMatches(CriteriaBuilder cb, Expression<String> nameField, String text) {
		Expression<String> normalizedName = ProductTextSearch.normalized(cb, nameField);
		String[] words = text.split("\\s+");
		List<Predicate> perWord = new ArrayList<>(words.length);
		for (String word : words) {
			if (!word.isEmpty()) {
				Expression<String> pattern = ProductTextSearch.normalized(cb,
						((HibernateCriteriaBuilder) cb).value("%" + ProductTextSearch.escapeLike(word) + "%"));
				perWord.add(cb.like(normalizedName, pattern, ProductTextSearch.LIKE_ESCAPE));
			}
		}
		return cb.and(perWord.toArray(new Predicate[0]));
	}

}

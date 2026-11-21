package com.mangateca.api.review.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/** Filtros combinables del listado de moderación (research R12): solo se combinan con {@code and} los presentes. */
public final class ReviewSpecifications {

	private ReviewSpecifications() {
	}

	public static Specification<Review> from(@Nullable UUID productId, @Nullable ReviewStatus status,
			@Nullable Integer rating) {
		return from(productId, status, rating, null);
	}

	public static Specification<Review> from(@Nullable UUID productId, @Nullable ReviewStatus status,
			@Nullable Integer rating, @Nullable UUID authorId) {
		List<Specification<Review>> filters = new ArrayList<>();
		if (productId != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("productId"), productId));
		}
		if (status != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("status"), status));
		}
		if (rating != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("rating"), rating));
		}
		if (authorId != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("authorId"), authorId));
		}
		return Specification.allOf(filters);
	}

}

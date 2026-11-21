package com.mangateca.api.review.application;

import com.mangateca.api.identity.UserActivityCounter;
import com.mangateca.api.review.domain.ReviewRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Reseñas de una cuenta, visibles u ocultas, para su detalle administrativo. */
@Component
@Transactional(readOnly = true)
class ReviewActivityCounter implements UserActivityCounter {

	private final ReviewRepository reviews;

	ReviewActivityCounter(ReviewRepository reviews) {
		this.reviews = reviews;
	}

	@Override
	public Metric metric() {
		return Metric.REVIEWS;
	}

	@Override
	public long countFor(UUID userId) {
		return this.reviews.countByAuthorId(userId);
	}

}

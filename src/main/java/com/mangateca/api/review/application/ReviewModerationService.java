package com.mangateca.api.review.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.identity.UserDisplayNames;
import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewRepository;
import com.mangateca.api.review.domain.ReviewSpecifications;
import com.mangateca.api.review.domain.ReviewStatus;
import com.mangateca.api.review.domain.ReviewTransitionException;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moderación de reseñas por el administrador: listar con filtros, ocultar con motivo y volver a mostrar. No edita ni
 * borra reseñas (FR-022). Títulos y nombres se resuelven por lote con los IDs de la página.
 */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class ReviewModerationService {

	private final ReviewRepository reviewRepository;

	private final CatalogProducts catalogProducts;

	private final UserDisplayNames userDisplayNames;

	private final Clock clock;

	private final RatingCache ratingCache;

	public ReviewModerationService(ReviewRepository reviewRepository, CatalogProducts catalogProducts,
			UserDisplayNames userDisplayNames, Clock clock, RatingCache ratingCache) {
		this.ratingCache = ratingCache;
		this.reviewRepository = reviewRepository;
		this.catalogProducts = catalogProducts;
		this.userDisplayNames = userDisplayNames;
		this.clock = clock;
	}

	/** Reseñas en cualquier estado, con los filtros presentes combinados; el orden lo trae el {@link Pageable}. */
	@Transactional(readOnly = true)
	public Page<ModeratedReview> list(@Nullable UUID productId, @Nullable ReviewStatus status,
			@Nullable Integer rating, Pageable pageable) {
		Page<Review> page = reviewRepository.findAll(ReviewSpecifications.from(productId, status, rating), pageable);
		Map<UUID, String> titles = productTitles(page.stream().map(Review::getProductId).collect(Collectors.toSet()));
		Map<UUID, String> names = userDisplayNames
			.findByIds(page.stream().map(Review::getAuthorId).collect(Collectors.toSet()));
		return page.map(review -> ModeratedReview.of(review, titles.getOrDefault(review.getProductId(), ""),
				names.getOrDefault(review.getAuthorId(), "")));
	}

	/** Oculta (con motivo) o vuelve a mostrar la reseña; una transición no permitida responde 409 sin cambios. */
	public ModeratedReview changeStatus(UUID adminId, UUID reviewId, ReviewStatus status, @Nullable String reason) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		ratingCache.invalidateAfterCommit();
		Review review = reviewRepository.findForUpdate(reviewId).orElseThrow(ReviewNotFoundException::new);
		try {
			switch (status) {
				case HIDDEN -> review.hide(Objects.requireNonNull(reason), adminId, clock.instant());
				case VISIBLE -> review.show();
			}
		}
		catch (ReviewTransitionException ex) {
			throw new ReviewStatusConflictException();
		}
		Map<UUID, String> titles = productTitles(Set.of(review.getProductId()));
		Map<UUID, String> names = userDisplayNames.findByIds(Set.of(review.getAuthorId()));
		return ModeratedReview.of(review, titles.getOrDefault(review.getProductId(), ""),
				names.getOrDefault(review.getAuthorId(), ""));
	}

	private Map<UUID, String> productTitles(Set<UUID> productIds) {
		return catalogProducts.findAllById(productIds)
			.stream()
			.collect(Collectors.toMap(ProductSnapshot::id, ProductSnapshot::title));
	}

}

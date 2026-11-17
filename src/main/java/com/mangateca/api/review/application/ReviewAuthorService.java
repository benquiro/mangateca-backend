package com.mangateca.api.review.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.order.CustomerPurchases;
import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewRepository;
import com.mangateca.api.review.domain.ReviewStatus;
import com.mangateca.api.review.domain.ReviewTransitionException;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Escrituras del cliente sobre sus propias reseñas. La identidad del autor siempre viene del token y toda reseña ajena
 * se comporta como inexistente (FR-007).
 */
@Service
@Transactional
@PreAuthorize("hasRole('CUSTOMER')")
public class ReviewAuthorService {

	private static final String AUTHOR_PRODUCT_CONSTRAINT = "reviews_author_product_uk";

	private final ReviewRepository reviewRepository;

	private final CatalogProducts catalogProducts;

	private final CustomerPurchases customerPurchases;

	private final Clock clock;

	private final RatingCache ratingCache;

	private final ProductMetricsRatingSync metricsSync;

	public ReviewAuthorService(ReviewRepository reviewRepository, CatalogProducts catalogProducts,
			CustomerPurchases customerPurchases, Clock clock, RatingCache ratingCache,
			ProductMetricsRatingSync metricsSync) {
		this.metricsSync = metricsSync;
		this.ratingCache = ratingCache;
		this.reviewRepository = reviewRepository;
		this.catalogProducts = catalogProducts;
		this.customerPurchases = customerPurchases;
		this.clock = clock;
	}

	/**
	 * Crea la reseña del autor. Orden de comprobación (R9): producto publicado, producto recibido, sin reseña previa.
	 * Una carrera entre dos creaciones simultáneas la resuelve la restricción única (R11).
	 */
	public MyReview create(UUID authorId, UUID productId, int rating, @Nullable String comment) {
		return create(authorId, productId, rating, null, comment);
	}

	public MyReview create(UUID authorId, UUID productId, int rating, @Nullable String title,
			@Nullable String comment) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		ratingCache.invalidateAfterCommit();
		ProductSnapshot product = publishedProduct(productId);
		if (!customerPurchases.hasReceived(authorId, productId)) {
			throw new ProductNotReceivedException();
		}
		if (reviewRepository.existsByAuthorIdAndProductId(authorId, productId)) {
			throw new ReviewAlreadyExistsException();
		}
		Review review = Review.create(productId, authorId, rating, title, comment, clock.instant());
		try {
			reviewRepository.saveAndFlush(review);
		}
		catch (DataIntegrityViolationException ex) {
			if (isAuthorProductViolation(ex)) {
				throw new ReviewAlreadyExistsException();
			}
			throw ex;
		}
		metricsSync.refresh(productId);
		return MyReview.of(review, product.title());
	}

	/**
	 * Edita la reseña propia. Orden de comprobación (R9), todo antes de mutar: reseña propia (404), no oculta (409
	 * estado), producto publicado (409 no disponible).
	 */
	public MyReview edit(UUID authorId, UUID reviewId, int rating, @Nullable String comment) {
		return edit(authorId, reviewId, rating, null, comment);
	}

	public MyReview edit(UUID authorId, UUID reviewId, int rating, @Nullable String title, @Nullable String comment) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		ratingCache.invalidateAfterCommit();
		Review review = reviewRepository.findOwnForUpdate(reviewId, authorId).orElseThrow(ReviewNotFoundException::new);
		if (review.getStatus() == ReviewStatus.HIDDEN) {
			throw new ReviewStatusConflictException();
		}
		ProductSnapshot product = publishedProduct(review.getProductId());
		try {
			review.edit(rating, title, comment, clock.instant());
		}
		catch (ReviewTransitionException ex) {
			throw new ReviewStatusConflictException();
		}
		metricsSync.refresh(review.getProductId());
		return MyReview.of(review, product.title());
	}

	/** Borra la reseña propia en cualquier estado, sin más condiciones (FR-009). */
	public void delete(UUID authorId, UUID reviewId) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		ratingCache.invalidateAfterCommit();
		Review review = reviewRepository.findOwnForUpdate(reviewId, authorId).orElseThrow(ReviewNotFoundException::new);
		reviewRepository.delete(review);
		metricsSync.refresh(review.getProductId());
	}

	private ProductSnapshot publishedProduct(UUID productId) {
		return catalogProducts.findAllById(Set.of(productId))
			.stream()
			.filter(product -> product.status() == ProductStatus.PUBLISHED)
			.findFirst()
			.orElseThrow(ReviewProductUnavailableException::new);
	}

	private static boolean isAuthorProductViolation(DataIntegrityViolationException ex) {
		String message = ex.getMostSpecificCause().getMessage();
		return message != null && message.contains(AUTHOR_PRODUCT_CONSTRAINT);
	}

}

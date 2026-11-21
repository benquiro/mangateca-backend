package com.mangateca.api.review.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.identity.UserDisplayNames;
import com.mangateca.api.review.ReviewModerated;
import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewRepository;
import com.mangateca.api.review.domain.ReviewSpecifications;
import com.mangateca.api.review.domain.ReviewStatus;
import com.mangateca.api.review.domain.ReviewTransitionException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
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

	private final AccountEmails accountEmails;

	private final Clock clock;

	private final RatingCache ratingCache;

	private final ApplicationEventPublisher events;

	private final ProductMetricsRatingSync metricsSync;

	public ReviewModerationService(ReviewRepository reviewRepository, CatalogProducts catalogProducts,
			UserDisplayNames userDisplayNames, AccountEmails accountEmails, Clock clock, RatingCache ratingCache,
			ApplicationEventPublisher events, ProductMetricsRatingSync metricsSync) {
		this.metricsSync = metricsSync;
		this.ratingCache = ratingCache;
		this.reviewRepository = reviewRepository;
		this.catalogProducts = catalogProducts;
		this.userDisplayNames = userDisplayNames;
		this.accountEmails = accountEmails;
		this.clock = clock;
		this.events = events;
	}

	/** Reseñas en cualquier estado, con los filtros presentes combinados; el orden lo trae el {@link Pageable}. */
	@Transactional(readOnly = true)
	public Page<ModeratedReview> list(@Nullable UUID productId, @Nullable ReviewStatus status,
			@Nullable Integer rating, @Nullable UUID authorId, Pageable pageable) {
		Page<Review> page = reviewRepository.findAll(ReviewSpecifications.from(productId, status, rating, authorId),
				pageable);
		Map<UUID, ProductSnapshot> products = products(
				page.stream().map(Review::getProductId).collect(Collectors.toSet()));
		Map<UUID, String> names = userDisplayNames
			.findByIds(page.stream().map(Review::getAuthorId).collect(Collectors.toSet()));
		Map<UUID, String> adminEmails = accountEmails.findByIds(
				page.stream().map(Review::getHiddenBy).filter(Objects::nonNull).collect(Collectors.toSet()));
		return page.map(review -> toView(review, products, names, adminEmails));
	}

	/** Oculta (con motivo) o vuelve a mostrar la reseña; una transición no permitida responde 409 sin cambios. */
	public ModeratedReview changeStatus(UUID adminId, UUID reviewId, ReviewStatus status, @Nullable String reason) {
		String adminEmail = accountEmails.findEnabledEmailById(adminId)
			.orElseThrow(() -> new IllegalStateException("El administrador no existe o está deshabilitado."));
		return changeStatus(adminId, adminEmail, reviewId, status, reason);
	}

	/** Oculta (con motivo) o vuelve a mostrar la reseña auditando con el correo ya verificado del administrador. */
	public ModeratedReview changeStatus(UUID adminId, String adminEmail, UUID reviewId, ReviewStatus status,
			@Nullable String reason) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		ratingCache.invalidateAfterCommit();
		Review review = reviewRepository.findForUpdate(reviewId).orElseThrow(ReviewNotFoundException::new);
		ReviewStatus previousStatus = review.getStatus();
		Instant now = clock.instant();
		try {
			switch (status) {
				case HIDDEN -> review.hide(Objects.requireNonNull(reason), adminId, now);
				case VISIBLE -> review.show();
			}
		}
		catch (ReviewTransitionException ex) {
			throw new ReviewStatusConflictException();
		}
		metricsSync.refresh(review.getProductId());
		events.publishEvent(new ReviewModerated(review.getId(), previousStatus.name(), review.getStatus().name(),
				review.getHiddenReason(), adminId, adminEmail, now));
		return toView(review, products(Set.of(review.getProductId())),
				userDisplayNames.findByIds(Set.of(review.getAuthorId())),
				review.getHiddenBy() == null ? Map.of() : Map.of(review.getHiddenBy(), adminEmail));
	}

	private static ModeratedReview toView(Review review, Map<UUID, ProductSnapshot> products,
			Map<UUID, String> names, Map<UUID, String> adminEmails) {
		ProductSnapshot product = products.get(review.getProductId());
		UUID hiddenBy = review.getHiddenBy();
		return ModeratedReview.of(review, product == null ? "" : product.title(),
				names.getOrDefault(review.getAuthorId(), ""), hiddenBy == null ? null : adminEmails.get(hiddenBy),
				product == null ? null : product.coverUrl());
	}

	private Map<UUID, ProductSnapshot> products(Set<UUID> productIds) {
		return catalogProducts.findAllById(productIds)
			.stream()
			.collect(Collectors.toMap(ProductSnapshot::id, Function.identity()));
	}

}

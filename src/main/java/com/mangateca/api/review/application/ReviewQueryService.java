package com.mangateca.api.review.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.identity.UserDisplayNames;
import com.mangateca.api.order.CustomerPurchases;
import com.mangateca.api.order.ReceivedProduct;
import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewRepository;
import com.mangateca.api.review.domain.ReviewStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lecturas de reseñas. La lista pública no exige rol; las consultas del cliente llevan su propio
 * {@code @PreAuthorize} (research R8). Títulos y nombres se resuelven por lote con los IDs de la página.
 */
@Service
@Transactional(readOnly = true)
public class ReviewQueryService {

	private final ReviewRepository reviewRepository;

	private final CatalogProducts catalogProducts;

	private final UserDisplayNames userDisplayNames;

	private final CustomerPurchases customerPurchases;

	public ReviewQueryService(ReviewRepository reviewRepository, CatalogProducts catalogProducts,
			UserDisplayNames userDisplayNames, CustomerPurchases customerPurchases) {
		this.reviewRepository = reviewRepository;
		this.catalogProducts = catalogProducts;
		this.userDisplayNames = userDisplayNames;
		this.customerPurchases = customerPurchases;
	}

	/**
	 * Reseñas visibles de un producto publicado, con el orden recibido. Un producto ausente o no publicado se comporta
	 * como inexistente.
	 */
	public Page<PublicReview> productReviews(UUID productId, Pageable pageable) {
		return productReviews(productId, null, pageable);
	}

	/** Igual que {@link #productReviews(UUID, Pageable)}, limitado a las reseñas con {@code rating} estrellas si no es nulo. */
	public Page<PublicReview> productReviews(UUID productId, @Nullable Integer rating, Pageable pageable) {
		boolean published = catalogProducts.findAllById(Set.of(productId))
			.stream()
			.anyMatch(product -> product.status() == ProductStatus.PUBLISHED);
		if (!published) {
			throw new ReviewNotFoundException();
		}
		Page<Review> page = rating == null
				? reviewRepository.findByProductIdAndStatus(productId, ReviewStatus.VISIBLE, pageable)
				: reviewRepository.findByProductIdAndStatusAndRating(productId, ReviewStatus.VISIBLE, rating, pageable);
		Map<UUID, String> names = userDisplayNames
			.findByIds(page.stream().map(Review::getAuthorId).collect(Collectors.toSet()));
		return page.map(review -> PublicReview.of(review, authorName(names, review)));
	}

	/** Todas las reseñas del autor, en cualquier estado, de la más reciente a la más antigua. */
	@PreAuthorize("hasRole('CUSTOMER')")
	public Page<MyReview> myReviews(UUID authorId, Pageable pageable) {
		Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(Sort.Direction.DESC, "createdAt", "id"));
		Page<Review> page = reviewRepository.findByAuthorId(authorId, ordered);
		Map<UUID, ProductSaleInfo> products = catalogProducts
			.findSaleInfoById(page.stream().map(Review::getProductId).collect(Collectors.toSet()))
			.stream()
			.collect(Collectors.toMap(ProductSaleInfo::id, product -> product));
		return page.map(review -> MyReview.of(review, products.get(review.getProductId())));
	}

	/**
	 * Productos publicados que el cliente recibió y no reseñó, el de entrega más reciente primero (research R5). Los
	 * filtros viven en tres módulos, por lo que se cruzan en memoria y se pagina el resultado.
	 */
	@PreAuthorize("hasRole('CUSTOMER')")
	public Page<ReviewableProduct> reviewableProducts(UUID customerId, Pageable pageable) {
		Set<UUID> reviewed = reviewRepository.findProductIdsByAuthorId(customerId);
		Map<UUID, Instant> deliveries = customerPurchases.findReceivedProducts(customerId)
			.stream()
			.filter(received -> !reviewed.contains(received.productId()))
			.collect(Collectors.toMap(ReceivedProduct::productId, ReceivedProduct::lastDeliveredAt));
		List<ReviewableProduct> all = catalogProducts.findSaleInfoById(deliveries.keySet())
			.stream()
			.filter(product -> product.status() == ProductStatus.PUBLISHED)
			.map(product -> toReviewable(product, deliveries.get(product.id())))
			.sorted(Comparator.comparing(ReviewableProduct::lastDeliveredAt)
				.reversed()
				.thenComparing(ReviewableProduct::productId))
			.toList();
		int from = (int) Math.min(pageable.getOffset(), all.size());
		int to = (int) Math.min(pageable.getOffset() + pageable.getPageSize(), all.size());
		return new PageImpl<>(all.subList(from, to), pageable, all.size());
	}

	private static ReviewableProduct toReviewable(ProductSaleInfo product, Instant lastDeliveredAt) {
		return new ReviewableProduct(product.id(), product.title(), product.coverUrl(), lastDeliveredAt);
	}

	private static String authorName(Map<UUID, String> names, Review review) {
		String name = names.get(review.getAuthorId());
		if (name == null) {
			throw new IllegalStateException("La reseña " + review.getId() + " no tiene un autor con nombre visible");
		}
		return name;
	}

}

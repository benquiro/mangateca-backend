package com.mangateca.api.catalog;

import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductHeader;
import com.mangateca.api.catalog.domain.ProductOffer;
import com.mangateca.api.catalog.domain.ProductOfferRepository;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductSaleHeader;
import com.mangateca.api.catalog.domain.PublicationStatus;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code catalog}, consumida por {@code inventory} y {@code cart}: lecturas de productos que
 * devuelven records, nunca entidades.
 */
@Service
@Transactional(readOnly = true)
public class CatalogProducts {

	private final ProductRepository productRepository;

	private final ProductOfferRepository offerRepository;

	private final Clock clock;

	public CatalogProducts(ProductRepository productRepository, ProductOfferRepository offerRepository,
			Clock clock) {
		this.productRepository = productRepository;
		this.offerRepository = offerRepository;
		this.clock = clock;
	}

	/** Los productos existentes entre {@code ids}, en cualquier estado y sin orden garantizado. */
	public List<ProductSnapshot> findAllById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return productRepository.findHeadersByIdIn(ids).stream().map(CatalogProducts::toSnapshot).toList();
	}

	/**
	 * Datos de venta de los productos existentes entre {@code ids}, en cualquier estado y sin orden garantizado. El
	 * precio es el efectivo en el instante de la llamada (la oferta vigente si la hay): carrito y pedido lo leen aquí,
	 * así que ninguno de los dos cambia (R5, FR-014a).
	 */
	public List<ProductSaleInfo> findSaleInfoById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		Map<UUID, ProductOffer> offers = this.offerRepository.findActiveByProductIdIn(ids, this.clock.instant())
			.stream()
			.collect(Collectors.toMap(ProductOffer::getProductId, offer -> offer, (first, second) -> first));
		return productRepository.findSaleInfoByIdIn(ids)
			.stream()
			.map(header -> toSaleInfo(header, offers.get(header.id())))
			.toList();
	}

	/** Portada de los productos existentes entre {@code ids}, en cualquier estado; sin consultar ofertas. */
	public Map<UUID, String> findCoverUrlsById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return productRepository.findSaleInfoByIdIn(ids)
			.stream()
			.collect(Collectors.toMap(ProductSaleHeader::id, ProductSaleHeader::coverUrl, (first, second) -> first));
	}

	/** Autores (por nombre) y editorial de los productos existentes entre {@code ids}, en una sola consulta. */
	public Map<UUID, ProductCredits> findCreditsById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return productRepository.findAllByIdIn(ids)
			.stream()
			.collect(Collectors.toMap(Product::getId,
					product -> new ProductCredits(
							product.getAuthors().stream().map(a -> new ProductCredits.Credit(a.getId(), a.getName())).toList(),
							new ProductCredits.Credit(product.getPublisher().getId(), product.getPublisher().getName()))));
	}

	/** IDs de todos los productos en el estado dado. */
	public Set<UUID> findIdsByStatus(ProductStatus status) {
		return productRepository.findIdsByStatus(toPublicationStatus(status));
	}

	private static ProductSnapshot toSnapshot(ProductHeader header) {
		return new ProductSnapshot(header.id(), header.title(), toProductStatus(header.status()),
				header.createdAt(), header.coverUrl());
	}

	private static ProductSaleInfo toSaleInfo(ProductSaleHeader header, @Nullable ProductOffer offer) {
		if (offer == null) {
			return new ProductSaleInfo(header.id(), header.title(), header.coverUrl(), header.price().amount(),
					toProductStatus(header.status()), null);
		}
		return new ProductSaleInfo(header.id(), header.title(), header.coverUrl(), offer.getSalePrice().amount(),
				toProductStatus(header.status()), new ProductSaleInfo.Offer(offer.getSalePrice().clpValue(),
						offer.getPreviousPrice().clpValue(), offer.getEndsAt()));
	}

	private static ProductStatus toProductStatus(PublicationStatus status) {
		return switch (status) {
			case DRAFT -> ProductStatus.DRAFT;
			case PUBLISHED -> ProductStatus.PUBLISHED;
			case UNPUBLISHED -> ProductStatus.UNPUBLISHED;
		};
	}

	private static PublicationStatus toPublicationStatus(ProductStatus status) {
		return switch (status) {
			case DRAFT -> PublicationStatus.DRAFT;
			case PUBLISHED -> PublicationStatus.PUBLISHED;
			case UNPUBLISHED -> PublicationStatus.UNPUBLISHED;
		};
	}

}

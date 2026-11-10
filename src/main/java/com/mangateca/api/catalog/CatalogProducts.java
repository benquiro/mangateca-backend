package com.mangateca.api.catalog;

import com.mangateca.api.catalog.domain.ProductHeader;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductSaleHeader;
import com.mangateca.api.catalog.domain.PublicationStatus;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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

	public CatalogProducts(ProductRepository productRepository) {
		this.productRepository = productRepository;
	}

	/** Los productos existentes entre {@code ids}, en cualquier estado y sin orden garantizado. */
	public List<ProductSnapshot> findAllById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return productRepository.findHeadersByIdIn(ids).stream().map(CatalogProducts::toSnapshot).toList();
	}

	/** Datos de venta de los productos existentes entre {@code ids}, en cualquier estado y sin orden garantizado. */
	public List<ProductSaleInfo> findSaleInfoById(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return productRepository.findSaleInfoByIdIn(ids).stream().map(CatalogProducts::toSaleInfo).toList();
	}

	/** IDs de todos los productos en el estado dado. */
	public Set<UUID> findIdsByStatus(ProductStatus status) {
		return productRepository.findIdsByStatus(toPublicationStatus(status));
	}

	private static ProductSnapshot toSnapshot(ProductHeader header) {
		return new ProductSnapshot(header.id(), header.title(), toProductStatus(header.status()),
				header.createdAt());
	}

	private static ProductSaleInfo toSaleInfo(ProductSaleHeader header) {
		return new ProductSaleInfo(header.id(), header.title(), header.coverUrl(), header.price().amount(),
				toProductStatus(header.status()));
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

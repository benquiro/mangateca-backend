package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.domain.ProductImageRepository;

/** Galería de un producto en orden: una sola consulta por id, sin recorrer las imágenes una a una (R11). */
@Component
@Transactional(readOnly = true)
public class ProductGallery {

	private final ProductImageRepository images;

	public ProductGallery(ProductImageRepository images) {
		this.images = images;
	}

	public List<ProductImageView> of(UUID productId) {
		return this.images.findByProductIdOrderByPosition(productId)
			.stream()
			.map(image -> new ProductImageView(image.getUrl(), image.getAltText()))
			.toList();
	}

}

package com.mangateca.api.catalog.application.admin;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.application.query.ProductImageView;
import com.mangateca.api.catalog.domain.ProductImage;
import com.mangateca.api.catalog.domain.ProductImageRepository;
import com.mangateca.api.catalog.domain.ProductRepository;

/**
 * Gestión de la galería de un producto (FR-020): la lista completa, de 0 a 10 imágenes, se reemplaza de una vez. El
 * producto se bloquea para serializar reemplazos concurrentes y todo cambio sube la generación del catálogo.
 */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class ProductImageAdminService {

	private final ProductImageRepository images;

	private final ProductRepository products;

	private final CatalogCache catalogCache;

	public ProductImageAdminService(ProductImageRepository images, ProductRepository products,
			CatalogCache catalogCache) {
		this.images = images;
		this.products = products;
		this.catalogCache = catalogCache;
	}

	/** Una imagen de la galería tal como la envía el administrador. */
	public record ImageInput(String url, String altText) {

	}

	/** Reemplaza la galería completa y devuelve lo guardado, en orden. */
	public List<ProductImageView> replace(UUID productId, List<ImageInput> inputs) {
		if (inputs.size() > ProductImage.MAX_PER_PRODUCT) {
			throw new IllegalArgumentException("a product admits at most " + ProductImage.MAX_PER_PRODUCT + " images");
		}
		this.products.findByIdForUpdate(productId).orElseThrow(CatalogNotFoundException::new);
		List<ProductImage> rows = IntStream.range(0, inputs.size())
			.mapToObj(index -> new ProductImage(productId, index, inputs.get(index).url(), inputs.get(index).altText()))
			.toList();
		this.catalogCache.invalidateAfterCommit();
		this.images.deleteAllByProductId(productId);
		return this.images.saveAllAndFlush(rows)
			.stream()
			.map(image -> new ProductImageView(image.getUrl(), image.getAltText()))
			.toList();
	}

}

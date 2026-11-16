package com.mangateca.api.catalog.domain;

import java.io.Serializable;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Imagen de la galería de un producto en una posición explícita (0..9), con texto alternativo obligatorio. */
@Entity
@Table(name = "product_images")
@IdClass(ProductImage.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProductImage {

	public static final int MAX_PER_PRODUCT = 10;

	public static final int URL_MAX_LENGTH = Product.COVER_URL_MAX_LENGTH;

	public static final int ALT_TEXT_MAX_LENGTH = 300;

	@Id
	@Column(name = "product_id", nullable = false, updatable = false)
	private UUID productId;

	@Id
	@Column(name = "position", nullable = false, updatable = false)
	private short position;

	@Column(name = "url", nullable = false, length = URL_MAX_LENGTH)
	private String url;

	@Column(name = "alt_text", nullable = false, length = ALT_TEXT_MAX_LENGTH)
	private String altText;

	public ProductImage(UUID productId, int position, String url, String altText) {
		if (position < 0 || position >= MAX_PER_PRODUCT) {
			throw new IllegalArgumentException("position must be between 0 and " + (MAX_PER_PRODUCT - 1));
		}
		if (url.isBlank() || url.length() > URL_MAX_LENGTH || !url.matches(Product.COVER_URL_REGEX)) {
			throw new IllegalArgumentException("url must be an https URL of at most " + URL_MAX_LENGTH + " characters");
		}
		if (altText.isBlank() || altText.length() > ALT_TEXT_MAX_LENGTH) {
			throw new IllegalArgumentException("altText must be non-blank and at most " + ALT_TEXT_MAX_LENGTH);
		}
		this.productId = productId;
		this.position = (short) position;
		this.url = url;
		this.altText = altText;
	}

	/** Clave compuesta {@code (product_id, position)}. */
	public record Key(UUID productId, short position) implements Serializable {

	}

}

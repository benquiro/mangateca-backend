package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.application.admin.ProductImageAdminService.ImageInput;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductImage;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Galería completa y ordenada de un producto: de 0 a 10 imágenes; `[]` la vacía. */
public record AdminProductImagesRequest(
		@Schema(description = "Imágenes adicionales en el orden de la galería (hasta 10); `[]` la vacía")
		@NotNull(message = "images es obligatorio")
		@Size(max = ProductImage.MAX_PER_PRODUCT, message = "Un producto admite hasta 10 imágenes")
		@Valid @Nullable List<@NotNull(message = "Cada imagen es obligatoria") @Valid Item> images) {

	public List<ImageInput> toInputs() {
		List<Item> items = this.images == null ? List.of() : this.images;
		return items.stream().map(item -> new ImageInput(Objects.requireNonNull(item.url()), Objects.requireNonNull(item.altText()))).toList();
	}

	/** Una imagen de la galería: URL https y texto alternativo obligatorio. */
	public record Item(
			@Schema(description = "URL https de la imagen", pattern = "^https://\\S+$")
			@NotBlank(message = "url es obligatoria")
			@Size(max = Product.COVER_URL_MAX_LENGTH, message = "url es demasiado larga")
			@Pattern(regexp = Product.COVER_URL_REGEX, message = "url debe ser https") @Nullable String url,
			@Schema(description = "Texto alternativo no vacío (hasta 300 caracteres)")
			@NotBlank(message = "altText es obligatorio")
			@Size(max = ProductImage.ALT_TEXT_MAX_LENGTH, message = "altText admite hasta 300 caracteres") @Nullable String altText) {

	}

}

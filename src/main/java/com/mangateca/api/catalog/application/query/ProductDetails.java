package com.mangateca.api.catalog.application.query;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.OfferWindow;
import com.mangateca.api.catalog.domain.ProductType;

/**
 * Vista inmutable del detalle de un producto, con los campos de {@code ProductDetailResponse} salvo el resumen de
 * calificaciones.
 */
public record ProductDetails(UUID id, String title, ProductType type, String synopsis, List<AuthorCreditView> authors,
		NamedView publisher, List<NamedView> genres, @Nullable String isbn, String language, int pageCount,
		LocalDate publicationDate, long price, String coverUrl, @Nullable NamedView series,
		@Nullable Integer volumeNumber, List<OfferWindow> offers, List<ProductImageView> images,
		@Nullable Long seriesVolumeCount) {

	public ProductDetails {
		authors = List.copyOf(authors);
		genres = List.copyOf(genres);
		offers = offers == null ? List.of() : List.copyOf(offers);
		images = images == null ? List.of() : List.copyOf(images);
	}

}

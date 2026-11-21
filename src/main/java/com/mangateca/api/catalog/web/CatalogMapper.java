package com.mangateca.api.catalog.web;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.admin.CollectionAdminService.CollectionStats;
import com.mangateca.api.catalog.application.admin.CollectionAdminService.CollectionWithProducts;
import com.mangateca.api.catalog.application.query.AuthorProfileView;
import com.mangateca.api.catalog.application.query.CollectionDetails;
import com.mangateca.api.catalog.application.query.CollectionSummaryView;
import com.mangateca.api.catalog.application.query.NamedView;
import com.mangateca.api.catalog.application.query.ProductCard;
import com.mangateca.api.catalog.application.query.ProductDetails;
import com.mangateca.api.catalog.application.query.ProductFacets;
import com.mangateca.api.catalog.application.query.ProductPricing;
import com.mangateca.api.catalog.application.query.ProductPricing.Priced;
import com.mangateca.api.catalog.application.query.StockStatus;
import com.mangateca.api.catalog.application.query.PublisherProfileView;
import com.mangateca.api.catalog.application.query.SearchSuggestions;
import com.mangateca.api.catalog.application.query.SeriesView;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Collection;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductHeader;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.Series;

/**
 * Mapeo de entidades del catálogo a DTOs de respuesta. Solo toca atributos cargados por el paso 2 del listado
 * (autores y serie) además de los campos simples.
 */
@Mapper(componentModel = "spring")
public interface CatalogMapper {

	@Mapping(target = "rating", source = "rating")
	@Mapping(target = "price", source = "priced.price")
	@Mapping(target = "offer", source = "priced.offer")
	@Mapping(target = "available", source = "stock.available")
	@Mapping(target = "lowStock", source = "stock.lowStock")
	@Mapping(target = "stockQuantity", source = "stock.stockQuantity")
	ProductSummaryResponse toSummary(ProductCard card, ProductRating rating, StockStatus stock, Priced priced);

	/** Resuelve el precio efectivo con el reloj al servir (R5): la tarjeta cacheada solo guarda ventanas de oferta. */
	default ProductSummaryResponse toSummary(ProductCard card, ProductRating rating, StockStatus stock,
			ProductPricing pricing) {
		return toSummary(card, rating, stock, pricing.resolve(card.price(), card.offers()));
	}

	@Mapping(target = "offer", ignore = true)
	@Mapping(target = "stockQuantity", constant = "0")
	AdminProductSummaryResponse toAdminSummary(Product product);

	default AdminProductSummaryResponse toAdminSummary(
			com.mangateca.api.catalog.application.admin.ProductAdminService.AdminProductCardView view) {
		Product p = view.product();
		ProductPricing.ActiveOffer offer = view.offer();
		return new AdminProductSummaryResponse(p.getId(), p.getTitle(), p.getType(),
				p.getAuthors().stream().map(this::toNamed).toList(), toNamed(p.getPublisher()), toLong(p.getPrice()),
				offer == null ? null : new OfferResponse(offer.salePrice(), offer.previousPrice(), offer.endsAt()),
				view.stockQuantity(), p.getCoverUrl(), toNamed(p.getSeries()), p.getVolumeNumber(), p.getStatus(),
				p.getVersion() == null ? 0L : p.getVersion());
	}

	@Mapping(target = "rating", source = "rating")
	@Mapping(target = "price", source = "priced.price")
	@Mapping(target = "offer", source = "priced.offer")
	@Mapping(target = "available", source = "stock.available")
	@Mapping(target = "lowStock", source = "stock.lowStock")
	@Mapping(target = "stockQuantity", source = "stock.stockQuantity")
	@Mapping(target = "series", expression = "java(toSeriesReference(details))")
	ProductDetailResponse toDetail(ProductDetails details, ProductRating rating, StockStatus stock, Priced priced);

	default ProductDetailResponse toDetail(ProductDetails details, ProductRating rating, StockStatus stock,
			ProductPricing pricing) {
		return toDetail(details, rating, stock, pricing.resolve(details.price(), details.offers()));
	}

	default @Nullable SeriesReferenceResponse toSeriesReference(ProductDetails details) {
		return details.series() == null ? null : new SeriesReferenceResponse(details.series().id(),
				details.series().name(), details.seriesVolumeCount() == null ? 0L : details.seriesVolumeCount());
	}

	@Mapping(target = "offer", ignore = true)
	@Mapping(target = "images", expression = "java(java.util.List.of())")
	AdminProductDetailResponse toAdminDetail(Product product);

	default AdminProductDetailResponse toAdminDetail(
			com.mangateca.api.catalog.application.admin.ProductAdminService.AdminProductDetailView view) {
		Product p = view.product();
		ProductPricing.ActiveOffer offer = view.offer();
		return new AdminProductDetailResponse(p.getId(), p.getTitle(), p.getType(), p.getSynopsis(),
				p.getAuthors().stream().map(this::toNamed).toList(), toNamed(p.getPublisher()),
				p.getGenres().stream().map(this::toNamed).toList(), toString(p.getIsbn()), p.getLanguage(),
				p.getPageCount(), p.getPublicationDate(), toLong(p.getPrice()),
				offer == null ? null : new OfferResponse(offer.salePrice(), offer.previousPrice(), offer.endsAt()),
				p.getCoverUrl(),
				view.images().stream().map(img -> new ProductImageResponse(img.url(), img.altText())).toList(),
				toNamed(p.getSeries()), p.getVolumeNumber(), p.getStatus(),
				p.getVersion() == null ? 0L : p.getVersion(), p.getCreatedAt(), p.getUpdatedAt(),
				p.getFirstPublishedAt(), java.util.Map.copyOf(p.getAuthorRoles()));
	}

	NamedResponse toNamed(NamedView view);

	SearchSuggestionsResponse toSuggestions(SearchSuggestions suggestions);

	AuthorProfileResponse toProfile(AuthorProfileView view);

	PublisherProfileResponse toProfile(PublisherProfileView view);

	ProductFacetsResponse toFacets(ProductFacets facets);

	CollectionSummaryResponse toSummary(CollectionSummaryView view);

	/** La colección pública con sus productos ya convertidos (valoración, stock y precio efectivo se resuelven al servir). */
	@Mapping(target = "products", source = "summaries")
	CollectionResponse toCollection(CollectionDetails details, List<ProductSummaryResponse> summaries);

	default AdminCollectionResponse toAdmin(Collection c, CollectionStats stats) {
		return new AdminCollectionResponse(c.getId(), c.getSlug(), c.getTitle(), c.getDescription(), c.getImageUrl(),
				c.getPosition(), c.getStatus(), c.getCreatedAt(), c.getUpdatedAt(), stats.productCount(),
				stats.coverUrls());
	}

	AdminCollectionProductResponse toAdminProduct(ProductHeader header);

	default AdminCollectionDetailResponse toAdminDetail(CollectionWithProducts view) {
		Collection c = view.collection();
		return new AdminCollectionDetailResponse(c.getId(), c.getSlug(), c.getTitle(), c.getDescription(),
				c.getImageUrl(), c.getPosition(), c.getStatus(), c.getCreatedAt(), c.getUpdatedAt(),
				view.products().stream().map(this::toAdminProduct).toList());
	}

	NamedResponse toNamed(Author author);

	NamedResponse toNamed(Publisher publisher);

	NamedResponse toNamed(Genre genre);

	@Nullable NamedResponse toNamed(@Nullable Series series);

	default SeriesResponse toSeries(Series series) {
		return new SeriesResponse(series.getId(), series.getName(), series.getDescription());
	}

	default SeriesResponse toSeries(SeriesView series, java.time.LocalDate today) {
		SeriesView.VolumeRelease next = series.nextVolume(today);
		return new SeriesResponse(series.id(), series.name(), series.description(), series.type(),
				series.genres().stream().map(this::toNamed).toList(),
				series.authors().stream().map(this::toNamed).toList(),
				series.publisher() == null ? null : toNamed(series.publisher()), series.volumeCount(),
				series.coverUrl(),
				next == null ? null : new SeriesResponse.NextVolumeResponse(next.productId(), next.volumeNumber(), next.publicationDate()));
	}

	default SeriesResponse toSeries(SeriesView series) {
		return toSeries(series, java.time.LocalDate.now(java.time.ZoneOffset.UTC));
	}

	default AdminClassificationResponse toAdminClassification(
			com.mangateca.api.catalog.application.admin.ClassificationAdminService.AdminClassificationView view) {
		return new AdminClassificationResponse(view.id(), view.name(), view.productCount(), view.biography(),
				view.description(), view.imageUrl());
	}

	default AdminSeriesResponse toAdminSeries(Series series) {
		return new AdminSeriesResponse(series.getId(), series.getName(), series.getDescription(), null, List.of(),
				List.of(), null, 0L, 0L, null, null);
	}

	default AdminSeriesResponse toAdminSeries(
			com.mangateca.api.catalog.application.admin.ClassificationAdminService.AdminSeriesView view,
			java.time.LocalDate today) {
		SeriesView series = view.series();
		SeriesView.VolumeRelease next = series.nextVolume(today);
		return new AdminSeriesResponse(series.id(), series.name(), series.description(), series.type(),
				series.genres().stream().map(this::toNamed).toList(),
				series.authors().stream().map(this::toNamed).toList(),
				series.publisher() == null ? null : toNamed(series.publisher()), series.volumeCount(),
				view.productCount(), series.coverUrl(),
				next == null ? null : new SeriesResponse.NextVolumeResponse(next.productId(), next.volumeNumber(), next.publicationDate()));
	}

	default @Nullable String toString(@Nullable Isbn isbn) {
		return isbn == null ? null : isbn.value();
	}

	default RatingOverviewResponse toRatingOverview(ProductRating rating) {
		return new RatingOverviewResponse(rating.average(), rating.count());
	}

	default RatingSummaryResponse toRatingSummary(ProductRating rating) {
		List<RatingSummaryResponse.StarCount> distribution = new ArrayList<>();
		for (int stars = 5; stars >= 1; stars--) {
			distribution.add(new RatingSummaryResponse.StarCount(stars, rating.distribution().get(stars)));
		}
		return new RatingSummaryResponse(rating.average(), rating.count(), distribution);
	}

	default long toLong(Money money) {
		return money.amount().longValueExact();
	}

}

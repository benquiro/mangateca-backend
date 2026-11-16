package com.mangateca.api.catalog.web;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.query.AuthorProfileView;
import com.mangateca.api.catalog.application.query.NamedView;
import com.mangateca.api.catalog.application.query.ProductCard;
import com.mangateca.api.catalog.application.query.ProductDetails;
import com.mangateca.api.catalog.application.query.ProductFacets;
import com.mangateca.api.catalog.application.query.PublisherProfileView;
import com.mangateca.api.catalog.application.query.SearchSuggestions;
import com.mangateca.api.catalog.application.query.SeriesView;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.Series;

/**
 * Mapeo de entidades del catálogo a DTOs de respuesta. Solo toca atributos cargados por el paso 2 del listado
 * (autores y serie) además de los campos simples.
 */
@Mapper(componentModel = "spring")
public interface CatalogMapper {

	@Mapping(target = "rating", source = "rating")
	ProductSummaryResponse toSummary(ProductCard card, ProductRating rating, boolean available);

	AdminProductSummaryResponse toAdminSummary(Product product);

	@Mapping(target = "rating", source = "rating")
	ProductDetailResponse toDetail(ProductDetails details, ProductRating rating);

	AdminProductDetailResponse toAdminDetail(Product product);

	NamedResponse toNamed(NamedView view);

	SearchSuggestionsResponse toSuggestions(SearchSuggestions suggestions);

	AuthorProfileResponse toProfile(AuthorProfileView view);

	PublisherProfileResponse toProfile(PublisherProfileView view);

	ProductFacetsResponse toFacets(ProductFacets facets);

	NamedResponse toNamed(Author author);

	NamedResponse toNamed(Publisher publisher);

	NamedResponse toNamed(Genre genre);

	@Nullable NamedResponse toNamed(@Nullable Series series);

	SeriesResponse toSeries(Series series);

	SeriesResponse toSeries(SeriesView series);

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

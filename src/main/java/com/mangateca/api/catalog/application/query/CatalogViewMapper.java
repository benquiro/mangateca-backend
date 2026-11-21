package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.data.domain.Page;

import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.Series;

/**
 * Convierte las entidades que devuelven los servicios de consulta (ya cargadas, con sus asociaciones) en las vistas
 * inmutables que guarda la caché (R2). Replica el formato que hoy aplica {@code CatalogMapper} al responder: los
 * autores y géneros llegan ordenados por la propia entidad ({@code @OrderBy("name, id")}).
 */
@Mapper(componentModel = "spring")
public interface CatalogViewMapper {

	@Mapping(target = "offers", ignore = true)
	@Mapping(target = "addedAt", source = "firstPublishedAt")
	ProductCard toCard(Product product);

	@Mapping(target = "offers", ignore = true)
	@Mapping(target = "images", ignore = true)
	@Mapping(target = "seriesVolumeCount", ignore = true)
	@Mapping(target = "authors", expression = "java(credits(product))")
	ProductDetails toDetails(Product product);

	/** Autores por nombre con su papel; el rol sale de {@code Product.authorRoles}. */
	default List<AuthorCreditView> credits(Product product) {
		return product.getAuthors()
			.stream()
			.map(author -> new AuthorCreditView(author.getId(), author.getName(),
					product.getAuthorRoles().get(author.getId())))
			.toList();
	}

	default SeriesView toSeries(Series series) {
		return new SeriesView(series.getId(), series.getName(), series.getDescription());
	}

	NamedView toNamed(Author author);

	NamedView toNamed(Publisher publisher);

	NamedView toNamed(Genre genre);

	@Nullable NamedView toNamed(@Nullable Series series);

	default @Nullable String toString(@Nullable Isbn isbn) {
		return isbn == null ? null : isbn.value();
	}

	default long toLong(Money money) {
		return money.amount().longValueExact();
	}

	default <E, V> CatalogPage<V> toPage(Page<E> page, Function<E, V> converter) {
		return new CatalogPage<>(page.getContent().stream().map(converter).toList(), page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}

}

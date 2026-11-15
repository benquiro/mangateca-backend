package com.mangateca.api.catalog.support;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.mangateca.api.catalog.application.query.CatalogViewMapperImpl;
import com.mangateca.api.catalog.application.query.CatalogPage;
import com.mangateca.api.catalog.application.query.NamedView;
import com.mangateca.api.catalog.application.query.ProductCard;
import com.mangateca.api.catalog.application.query.ProductDetails;
import com.mangateca.api.catalog.application.query.SeriesView;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.Series;

/**
 * Convierte las entidades de {@link CatalogFixtures} en las vistas que devuelve {@code CatalogReads}, con el mismo
 * mapper que usa la aplicación, para que los tests de controlador mockeen la fachada con datos realistas.
 */
public final class CatalogViews {

	private static final CatalogViewMapperImpl MAPPER = new CatalogViewMapperImpl();

	private CatalogViews() {
	}

	public static ProductCard card(Product product) {
		return MAPPER.toCard(product);
	}

	public static ProductDetails details(Product product) {
		return MAPPER.toDetails(product);
	}

	public static SeriesView series(Series series) {
		return MAPPER.toSeries(series);
	}

	public static NamedView named(Genre genre) {
		return MAPPER.toNamed(genre);
	}

	public static NamedView named(Author author) {
		return MAPPER.toNamed(author);
	}

	public static NamedView named(Publisher publisher) {
		return MAPPER.toNamed(publisher);
	}

	/** Página de tarjetas con los metadatos que calcularía Spring Data para el {@link Pageable} pedido. */
	public static CatalogPage<ProductCard> cards(List<Product> products, Pageable pageable, long total) {
		return page(products, pageable, total, CatalogViews::card);
	}

	public static <E, V> CatalogPage<V> page(List<E> items, Pageable pageable, long total, Function<E, V> converter) {
		Page<E> page = new PageImpl<>(items, pageable, total);
		return MAPPER.toPage(page, converter);
	}

}

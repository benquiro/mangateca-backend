package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Criterios de búsqueda y filtrado del catálogo. Todos son opcionales; {@link #NONE} no restringe nada.
 * {@code publishedFrom} y {@code publishedTo} son inclusivos; {@code available} solo filtra cuando es {@code true};
 * {@code ranking} sustituye al orden por clave y se aplica en la propia consulta. {@code onSale} solo filtra cuando es
 * {@code true}. {@code at} es el instante con el que se resuelve el precio efectivo (ofertas); solo lo fija la fachada
 * de lectura en las consultas que no usan caché, así que no forma parte de ninguna clave de caché.
 */
public record ProductSearchCriteria(@Nullable String text, @Nullable ProductType type, @Nullable UUID genreId,
		@Nullable UUID authorId, @Nullable UUID publisherId, @Nullable UUID seriesId, @Nullable Money minPrice,
		@Nullable Money maxPrice, @Nullable LocalDate publishedFrom, @Nullable LocalDate publishedTo,
		@Nullable Boolean available, @Nullable ProductRanking ranking, @Nullable Boolean onSale,
		@Nullable Instant at) {

	public static final ProductSearchCriteria NONE = new ProductSearchCriteria(null, null, null, null, null, null,
			null, null);

	/** Criterios sin filtros de publicación, disponibilidad ni orden por métricas (catálogo 1.1.0). */
	public ProductSearchCriteria(@Nullable String text, @Nullable ProductType type, @Nullable UUID genreId,
			@Nullable UUID authorId, @Nullable UUID publisherId, @Nullable UUID seriesId, @Nullable Money minPrice,
			@Nullable Money maxPrice) {
		this(text, type, genreId, authorId, publisherId, seriesId, minPrice, maxPrice, null, null, null, null, null,
				null);
	}

	/** Criterios con todos los filtros de la 034 salvo las ofertas (catálogo anterior a US5). */
	public ProductSearchCriteria(@Nullable String text, @Nullable ProductType type, @Nullable UUID genreId,
			@Nullable UUID authorId, @Nullable UUID publisherId, @Nullable UUID seriesId, @Nullable Money minPrice,
			@Nullable Money maxPrice, @Nullable LocalDate publishedFrom, @Nullable LocalDate publishedTo,
			@Nullable Boolean available, @Nullable ProductRanking ranking) {
		this(text, type, genreId, authorId, publisherId, seriesId, minPrice, maxPrice, publishedFrom, publishedTo,
				available, ranking, null, null);
	}

	/** Mismos criterios con el instante de resolución del precio efectivo. */
	public ProductSearchCriteria at(Instant instant) {
		return new ProductSearchCriteria(text, type, genreId, authorId, publisherId, seriesId, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, instant);
	}

	/** El precio depende de las ofertas vigentes: filtro por oferta o por rango de precio. */
	public boolean dependsOnEffectivePrice() {
		return Boolean.TRUE.equals(onSale) || minPrice != null || maxPrice != null;
	}

	/** Mismos filtros sin el de género: base del recuento de géneros (cada opción cuenta como si se eligiera ella). */
	public ProductSearchCriteria withoutGenre() {
		return new ProductSearchCriteria(text, type, null, authorId, publisherId, seriesId, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutAuthor() {
		return new ProductSearchCriteria(text, type, genreId, null, publisherId, seriesId, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutPublisher() {
		return new ProductSearchCriteria(text, type, genreId, authorId, null, seriesId, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutSeries() {
		return new ProductSearchCriteria(text, type, genreId, authorId, publisherId, null, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutText() {
		return new ProductSearchCriteria(null, type, genreId, authorId, publisherId, seriesId, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

}

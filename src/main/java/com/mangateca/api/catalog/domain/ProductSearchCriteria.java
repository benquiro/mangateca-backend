package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Criterios de búsqueda y filtrado del catálogo. Todos son opcionales; {@link #NONE} no restringe nada.
 * {@code publishedFrom} y {@code publishedTo} son inclusivos; {@code available} solo filtra cuando es {@code true};
 * {@code ranking} sustituye al orden por clave y se aplica en la propia consulta. {@code onSale} solo filtra cuando es
 * {@code true}. {@code at} es el instante con el que se resuelve el precio efectivo (ofertas); solo lo fija la fachada
 * de lectura en las consultas que no usan caché, así que no forma parte de ninguna clave de caché. Los filtros de
 * tipo, género, autor, editorial y serie admiten varios valores: dentro de un mismo filtro basta con cumplir uno
 * (unión) y los filtros distintos se combinan con «y»; un conjunto vacío no filtra.
 */
public record ProductSearchCriteria(@Nullable String text, @Nullable Set<ProductType> types,
		@Nullable Set<UUID> genreIds, @Nullable Set<UUID> authorIds, @Nullable Set<UUID> publisherIds,
		@Nullable Set<UUID> seriesIds, @Nullable Money minPrice, @Nullable Money maxPrice,
		@Nullable LocalDate publishedFrom, @Nullable LocalDate publishedTo, @Nullable Boolean available,
		@Nullable ProductRanking ranking, @Nullable Boolean onSale, @Nullable Instant at) {

	/** Los conjuntos nulos son vacíos y todos son inmutables; la igualdad no depende del orden (clave de caché). */
	public ProductSearchCriteria {
		types = types == null ? Set.of() : Set.copyOf(types);
		genreIds = genreIds == null ? Set.of() : Set.copyOf(genreIds);
		authorIds = authorIds == null ? Set.of() : Set.copyOf(authorIds);
		publisherIds = publisherIds == null ? Set.of() : Set.copyOf(publisherIds);
		seriesIds = seriesIds == null ? Set.of() : Set.copyOf(seriesIds);
	}

	/** Conjunto de un solo valor, o vacío si es nulo. */
	public static <T> Set<T> one(@Nullable T value) {
		return value == null ? Set.of() : Set.of(value);
	}

	public static final ProductSearchCriteria NONE = new ProductSearchCriteria(null, null, null, null, null, null,
			null, null);

	/** Criterios sin filtros de publicación, disponibilidad ni orden por métricas (catálogo 1.1.0). */
	public ProductSearchCriteria(@Nullable String text, @Nullable ProductType type, @Nullable UUID genreId,
			@Nullable UUID authorId, @Nullable UUID publisherId, @Nullable UUID seriesId, @Nullable Money minPrice,
			@Nullable Money maxPrice) {
		this(text, one(type), one(genreId), one(authorId), one(publisherId), one(seriesId), minPrice, maxPrice, null,
				null, null, null, null, null);
	}

	/** Criterios con todos los filtros de la 034 salvo las ofertas (catálogo anterior a US5). */
	public ProductSearchCriteria(@Nullable String text, @Nullable ProductType type, @Nullable UUID genreId,
			@Nullable UUID authorId, @Nullable UUID publisherId, @Nullable UUID seriesId, @Nullable Money minPrice,
			@Nullable Money maxPrice, @Nullable LocalDate publishedFrom, @Nullable LocalDate publishedTo,
			@Nullable Boolean available, @Nullable ProductRanking ranking) {
		this(text, one(type), one(genreId), one(authorId), one(publisherId), one(seriesId), minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, null, null);
	}

	/** Mismos criterios con el instante de resolución del precio efectivo. */
	public ProductSearchCriteria at(Instant instant) {
		return new ProductSearchCriteria(text, types, genreIds, authorIds, publisherIds, seriesIds, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, instant);
	}

	/** El precio depende de las ofertas vigentes: filtro por oferta o por rango de precio. */
	public boolean dependsOnEffectivePrice() {
		return Boolean.TRUE.equals(onSale) || minPrice != null || maxPrice != null;
	}

	/** Mismos filtros sin el de género: base del recuento de géneros (cada opción cuenta como si se eligiera ella). */
	public ProductSearchCriteria withoutGenre() {
		return new ProductSearchCriteria(text, types, null, authorIds, publisherIds, seriesIds, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutAuthor() {
		return new ProductSearchCriteria(text, types, genreIds, null, publisherIds, seriesIds, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutPublisher() {
		return new ProductSearchCriteria(text, types, genreIds, authorIds, null, seriesIds, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutSeries() {
		return new ProductSearchCriteria(text, types, genreIds, authorIds, publisherIds, null, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

	public ProductSearchCriteria withoutText() {
		return new ProductSearchCriteria(null, types, genreIds, authorIds, publisherIds, seriesIds, minPrice, maxPrice,
				publishedFrom, publishedTo, available, ranking, onSale, at);
	}

}

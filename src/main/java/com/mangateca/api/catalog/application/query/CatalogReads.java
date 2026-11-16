package com.mangateca.api.catalog.application.query;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.ProductRatings;
import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.domain.ProductRanking;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.platform.SharedGenerations;
import com.mangateca.api.platform.SharedGenerations.Region;

/**
 * Fachada de lectura pública del catálogo con caché (R2, FR-001). <strong>No</strong> es transaccional a propósito:
 * un acierto no debe tomar una conexión ni abrir una transacción. Al fallar, delega en los servicios de consulta
 * actuales ({@code readOnly}, sin cambios) y guarda la vista inmutable resultante, nunca la entidad.
 *
 * <p>
 * Cada lectura toma la generación de {@link CatalogCache} <em>antes</em> de cargar (R3). Los errores no se guardan
 * (FR-007). Las calificaciones y la disponibilidad de stock no pasan por aquí: las primeras vienen de su propio
 * puerto y la segunda nunca se cachea (FR-008).
 */
@Service
public class CatalogReads {

	private final CatalogCache cache;

	private final ProductQueryService products;

	private final ClassificationQueryService classifications;

	private final CatalogViewMapper views;

	private final ProductRatings ratings;

	public CatalogReads(CatalogCache cache, ProductQueryService products, ClassificationQueryService classifications,
			CatalogViewMapper views, ProductRatings ratings) {
		this.cache = cache;
		this.products = products;
		this.classifications = classifications;
		this.views = views;
		this.ratings = ratings;
	}

	/**
	 * Las páginas ordenadas por valoración o ventas suman a la clave la generación de su región (una reseña o una
	 * recarga horaria las invalida sin esperar al TTL). Con {@code available=true} no hay caché: el stock cambia sin
	 * subir ninguna generación (research R4).
	 */
	public CatalogPage<ProductCard> searchProducts(ProductSearchCriteria criteria, Pageable pageable) {
		Supplier<CatalogPage<ProductCard>> loader = () -> this.views
			.toPage(this.products.search(criteria, pageable), this.views::toCard);
		if (Boolean.TRUE.equals(criteria.available())) {
			return loader.get();
		}
		long generation = this.cache.generation();
		long secondary = secondaryGeneration(criteria.ranking());
		if (secondary < 0) {
			generation = SharedGenerations.UNAVAILABLE;
		}
		return this.cache.get(CatalogCache.PRODUCT_PAGES, generation, new ProductPageRequest(criteria,
				pageable.getPageNumber(), pageable.getPageSize(), pageable.getSort(), secondary), loader);
	}

	private long secondaryGeneration(@Nullable ProductRanking ranking) {
		if (ranking == null) {
			return 0;
		}
		return this.cache.generation(ranking == ProductRanking.RATING ? Region.RATINGS : Region.SALES);
	}

	public ProductDetails product(UUID id) {
		return this.cache.get(CatalogCache.PRODUCT_DETAILS, this.cache.generation(), id,
				() -> this.views.toDetails(this.products.detail(id)));
	}

	public CatalogPage<ProductCard> volumes(UUID seriesId, Pageable pageable) {
		return this.cache.get(CatalogCache.SERIES_VOLUMES, this.cache.generation(),
				new VolumesRequest(seriesId, pageable.getPageNumber(), pageable.getPageSize()),
				() -> this.views.toPage(this.products.volumes(seriesId, pageable), this.views::toCard));
	}

	public SeriesView series(UUID id) {
		return this.cache.get(CatalogCache.SERIES_DETAILS, this.cache.generation(), id,
				() -> this.views.toSeries(this.classifications.seriesDetail(id)));
	}

	public CatalogPage<NamedView> genres(Pageable pageable) {
		return classification(Kind.GENRES, pageable,
				() -> this.views.toPage(this.classifications.listGenres(pageable), this.views::toNamed));
	}

	public CatalogPage<NamedView> authors(Pageable pageable) {
		return classification(Kind.AUTHORS, pageable,
				() -> this.views.toPage(this.classifications.listAuthors(pageable), this.views::toNamed));
	}

	public CatalogPage<NamedView> publishers(Pageable pageable) {
		return classification(Kind.PUBLISHERS, pageable,
				() -> this.views.toPage(this.classifications.listPublishers(pageable), this.views::toNamed));
	}

	public CatalogPage<SeriesView> seriesPage(Pageable pageable) {
		return classification(Kind.SERIES, pageable,
				() -> this.views.toPage(this.classifications.listSeries(pageable), this.views::toSeries));
	}

	/** Calificaciones: delega en el puerto (su caché vive en {@code review}); nunca en {@code ProductQueryService}. */
	public Map<UUID, ProductRating> ratingsOf(Collection<UUID> productIds) {
		return this.ratings.findByProductIds(productIds);
	}

	private <T> CatalogPage<T> classification(Kind kind, Pageable pageable, java.util.function.Supplier<CatalogPage<T>> loader) {
		return this.cache.get(CatalogCache.CLASSIFICATION_PAGES, this.cache.generation(),
				new ClassificationRequest(kind, pageable.getPageNumber(), pageable.getPageSize()), loader);
	}

	private enum Kind {

		GENRES, AUTHORS, PUBLISHERS, SERIES

	}

	private record ProductPageRequest(ProductSearchCriteria criteria, int page, int size,
			org.springframework.data.domain.Sort sort, long secondaryGeneration) {

	}

	private record VolumesRequest(UUID seriesId, int page, int size) {

	}

	private record ClassificationRequest(Kind kind, int page, int size) {

	}

}

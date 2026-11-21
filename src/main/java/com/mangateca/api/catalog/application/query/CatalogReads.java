package com.mangateca.api.catalog.application.query;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.ProductRatings;
import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.domain.OfferWindow;
import com.mangateca.api.catalog.domain.ProductMetric;
import com.mangateca.api.catalog.domain.ProductMetricRepository;
import com.mangateca.api.catalog.domain.ProductRanking;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.SeriesSearchCriteria;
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

	private final ProductFacetService facets;

	private final ProductMetricRepository metrics;

	private final RelatedProductService related;

	private final ProductOfferWindows offerWindows;

	private final CollectionService collections;

	private final ProductGallery gallery;

	private final Clock clock;

	/** Mismo umbral que el módulo de inventario; se lee de la propiedad para no depender de ese módulo. */
	private final int lowStockThreshold;

	public CatalogReads(CatalogCache cache, ProductQueryService products, ClassificationQueryService classifications,
			CatalogViewMapper views, ProductRatings ratings, ProductFacetService facets,
			ProductMetricRepository metrics, RelatedProductService related, ProductOfferWindows offerWindows,
			CollectionService collections, ProductGallery gallery, Clock clock,
			@Value("${mangateca.inventory.low-stock-threshold:5}") int lowStockThreshold) {
		this.lowStockThreshold = lowStockThreshold;
		this.collections = collections;
		this.gallery = gallery;
		this.offerWindows = offerWindows;
		this.clock = clock;
		this.related = related;
		this.facets = facets;
		this.metrics = metrics;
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
		boolean priced = criteria.dependsOnEffectivePrice() || pageable.getSort().getOrderFor("price") != null;
		ProductSearchCriteria resolved = priced ? criteria.at(this.clock.instant()) : criteria;
		Supplier<CatalogPage<ProductCard>> loader = () -> withOffers(
				this.views.toPage(this.products.search(resolved, pageable), this.views::toCard));
		if (Boolean.TRUE.equals(criteria.available()) || priced) {
			// Sin caché: el stock cambia sin subir la generación y el conjunto o el orden dependen del precio efectivo.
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

	/**
	 * Recuentos por grupo. Con precio o {@code available=true} no hay caché: el rango admite infinitos valores y el
	 * stock cambia sin subir la generación (research R6).
	 */
	public ProductFacets facets(ProductSearchCriteria criteria) {
		if (criteria.dependsOnEffectivePrice() || Boolean.TRUE.equals(criteria.available())) {
			return this.facets.facets(criteria.at(this.clock.instant()));
		}
		return this.cache.get(CatalogCache.PRODUCT_FACETS, this.cache.generation(), criteria,
				() -> this.facets.facets(criteria));
	}

	public ProductDetails product(UUID id) {
		return this.cache.get(CatalogCache.PRODUCT_DETAILS, this.cache.generation(), id,
				() -> withSeriesVolumes(withGallery(withOffers(this.views.toDetails(this.products.detail(id))))));
	}

	private ProductDetails withSeriesVolumes(ProductDetails details) {
		if (details.series() == null) {
			return details;
		}
		return new ProductDetails(details.id(), details.title(), details.type(), details.synopsis(), details.authors(),
				details.publisher(), details.genres(), details.isbn(), details.language(), details.pageCount(),
				details.publicationDate(), details.price(), details.coverUrl(), details.series(), details.volumeNumber(),
				details.offers(), details.images(), this.products.publishedVolumeCount(details.series().id()));
	}

	public CatalogPage<ProductCard> volumes(UUID seriesId, Pageable pageable) {
		return volumes(seriesId, null, pageable);
	}

	public CatalogPage<ProductCard> volumes(UUID seriesId, @Nullable Boolean available, Pageable pageable) {
		Supplier<CatalogPage<ProductCard>> loader = () -> withOffers(
				this.views.toPage(this.products.volumes(seriesId, available, pageable), this.views::toCard));
		if (Boolean.TRUE.equals(available)) {
			return loader.get();
		}
		return this.cache.get(CatalogCache.SERIES_VOLUMES, this.cache.generation(),
				new VolumesRequest(seriesId, pageable.getPageNumber(), pageable.getPageSize(), pageable.getSort()),
				loader);
	}

	public SeriesView series(UUID id) {
		return this.cache.get(CatalogCache.SERIES_DETAILS, this.cache.generation(), id,
				() -> this.classifications.seriesViewDetail(id));
	}

	/** Tarjetas de los productos relacionados, en orden de prioridad (R8); valoración y stock se completan después. */
	public List<ProductCard> related(UUID id) {
		return this.cache.get(CatalogCache.RELATED_PRODUCTS, this.cache.generation(), id,
				() -> withOffers(this.related.related(id).stream().map(this.views::toCard).toList()));
	}

	/** Colecciones publicadas por posición y slug, sin productos. */
	public CatalogPage<CollectionSummaryView> collections(Pageable pageable) {
		return this.cache.get(CatalogCache.COLLECTIONS, this.cache.generation(),
				new CollectionPageRequest(pageable.getPageNumber(), pageable.getPageSize()),
				() -> this.views.toPage(this.collections.published(pageable), CollectionService::summary));
	}

	/** Colección publicada con sus productos publicados, en orden; el precio se resuelve al servir (R5, R10). */
	public CollectionDetails collection(String slug) {
		return this.cache.get(CatalogCache.COLLECTIONS, this.cache.generation(), new CollectionSlugRequest(slug),
				() -> withOffers(this.collections.detail(slug)));
	}

	public AuthorProfileView authorProfile(UUID id) {
		return this.cache.get(CatalogCache.CLASSIFICATION_PROFILES, this.cache.generation(),
				new ProfileRequest(Kind.AUTHORS, id), () -> this.classifications.authorProfile(id));
	}

	public PublisherProfileView publisherProfile(UUID id) {
		return this.cache.get(CatalogCache.CLASSIFICATION_PROFILES, this.cache.generation(),
				new ProfileRequest(Kind.PUBLISHERS, id), () -> this.classifications.publisherProfile(id));
	}

	public CatalogPage<NamedView> genres(Pageable pageable) {
		return classification(Kind.GENRES, pageable,
				() -> this.views.toPage(this.classifications.listGenres(pageable), this.views::toNamed));
	}

	public CatalogPage<NamedView> authors(Pageable pageable) {
		return authors(null, pageable);
	}

	/** Autores visibles, opcionalmente filtrados por nombre; el texto forma parte de la clave de caché. */
	public CatalogPage<NamedView> authors(@Nullable String q, Pageable pageable) {
		String text = normalizedQuery(q);
		return classification(Kind.AUTHORS, text, pageable,
				() -> this.views.toPage(this.classifications.listAuthors(text, pageable), this.views::toNamed));
	}

	public CatalogPage<NamedView> publishers(Pageable pageable) {
		return publishers(null, pageable);
	}

	/** Editoriales visibles, opcionalmente filtradas por nombre; el texto forma parte de la clave de caché. */
	public CatalogPage<NamedView> publishers(@Nullable String q, Pageable pageable) {
		String text = normalizedQuery(q);
		return classification(Kind.PUBLISHERS, text, pageable,
				() -> this.views.toPage(this.classifications.listPublishers(text, pageable), this.views::toNamed));
	}

	private static @Nullable String normalizedQuery(@Nullable String q) {
		return q == null || q.isBlank() ? null : q.strip();
	}

	public CatalogPage<SeriesView> seriesPage(Pageable pageable) {
		return seriesPage(SeriesSearchCriteria.EMPTY, pageable);
	}

	public CatalogPage<SeriesView> seriesPage(SeriesSearchCriteria criteria, Pageable pageable) {
		return this.cache.get(CatalogCache.CLASSIFICATION_PAGES, this.cache.generation(),
				new SeriesPageRequest(criteria, pageable.getPageNumber(), pageable.getPageSize()),
				() -> this.views.toPage(this.classifications.listSeriesViews(criteria, pageable), s -> s));
	}

	/** La misma tarjeta con las ventanas de oferta del producto (el precio se resuelve al servir, R5). */
	private static ProductCard attach(ProductCard card, List<OfferWindow> windows) {
		return new ProductCard(card.id(), card.title(), card.type(), card.authors(), card.price(), card.coverUrl(),
				card.series(), card.volumeNumber(), windows, card.publicationDate(), card.addedAt());
	}

	private CatalogPage<ProductCard> withOffers(CatalogPage<ProductCard> page) {
		Map<UUID, List<OfferWindow>> windows = this.offerWindows.of(page.content().stream().map(ProductCard::id).toList());
		return page.map(card -> attach(card, windows.getOrDefault(card.id(), List.of())));
	}

	private List<ProductCard> withOffers(List<ProductCard> cards) {
		Map<UUID, List<OfferWindow>> windows = this.offerWindows.of(cards.stream().map(ProductCard::id).toList());
		return cards.stream().map(card -> attach(card, windows.getOrDefault(card.id(), List.of()))).toList();
	}

	private ProductDetails withOffers(ProductDetails details) {
		List<OfferWindow> windows = this.offerWindows.of(List.of(details.id())).getOrDefault(details.id(), List.of());
		return new ProductDetails(details.id(), details.title(), details.type(), details.synopsis(), details.authors(),
				details.publisher(), details.genres(), details.isbn(), details.language(), details.pageCount(),
				details.publicationDate(), details.price(), details.coverUrl(), details.series(), details.volumeNumber(),
				windows, details.images(), details.seriesVolumeCount());
	}

	/** La misma ficha con su galería, cargada con una sola consulta por id (R11). */
	private ProductDetails withGallery(ProductDetails details) {
		return new ProductDetails(details.id(), details.title(), details.type(), details.synopsis(), details.authors(),
				details.publisher(), details.genres(), details.isbn(), details.language(), details.pageCount(),
				details.publicationDate(), details.price(), details.coverUrl(), details.series(), details.volumeNumber(),
				details.offers(), this.gallery.of(details.id()), details.seriesVolumeCount());
	}

	private CollectionDetails withOffers(CollectionDetails details) {
		return new CollectionDetails(details.slug(), details.title(), details.description(), details.imageUrl(),
				details.position(), withOffers(details.products()));
	}

	/** Calificaciones: delega en el puerto (su caché vive en {@code review}); nunca en {@code ProductQueryService}. */
	public Map<UUID, ProductRating> ratingsOf(Collection<UUID> productIds) {
		return this.ratings.findByProductIds(productIds);
	}

	/**
	 * Disponibilidad de los productos dados según la proyección, en una sola consulta y siempre después de la caché de
	 * páginas (FR-005): la marca no se guarda, porque el stock cambia sin subir ninguna generación. Sin fila de
	 * métricas, no hay stock.
	 */
	public Map<UUID, StockStatus> stockOf(Collection<UUID> productIds) {
		if (productIds.isEmpty()) {
			return Map.of();
		}
		return this.metrics.findAllByProductIdIn(productIds)
			.stream()
			.collect(Collectors.toUnmodifiableMap(ProductMetric::getProductId,
					metric -> StockStatus.of(metric.isInStock(), metric.getStockQuantity(), this.lowStockThreshold)));
	}

	public StockStatus stockOf(UUID productId) {
		return stockOf(Set.of(productId)).getOrDefault(productId, StockStatus.OUT_OF_STOCK);
	}

	private <T> CatalogPage<T> classification(Kind kind, Pageable pageable, java.util.function.Supplier<CatalogPage<T>> loader) {
		return classification(kind, null, pageable, loader);
	}

	private <T> CatalogPage<T> classification(Kind kind, @Nullable String q, Pageable pageable,
			java.util.function.Supplier<CatalogPage<T>> loader) {
		return this.cache.get(CatalogCache.CLASSIFICATION_PAGES, this.cache.generation(),
				new ClassificationRequest(kind, pageable.getPageNumber(), pageable.getPageSize(), q), loader);
	}

	private record CollectionPageRequest(int page, int size) {

	}

	private record CollectionSlugRequest(String slug) {

	}

	private record ProfileRequest(Kind kind, UUID id) {

	}

	private enum Kind {

		GENRES, AUTHORS, PUBLISHERS, SERIES

	}

	private record ProductPageRequest(ProductSearchCriteria criteria, int page, int size,
			org.springframework.data.domain.Sort sort, long secondaryGeneration) {

	}

	private record VolumesRequest(UUID seriesId, int page, int size, org.springframework.data.domain.Sort sort) {

	}

	private record SeriesPageRequest(SeriesSearchCriteria criteria, int page, int size) {

	}

	private record ClassificationRequest(Kind kind, int page, int size, @Nullable String q) {

	}

}

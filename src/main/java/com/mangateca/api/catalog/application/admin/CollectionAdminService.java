package com.mangateca.api.catalog.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Collection;
import com.mangateca.api.catalog.domain.CollectionProduct;
import com.mangateca.api.catalog.domain.CollectionProductRepository;
import com.mangateca.api.catalog.domain.CollectionRepository;
import com.mangateca.api.catalog.domain.CollectionStatus;
import com.mangateca.api.catalog.domain.ProductHeader;
import com.mangateca.api.catalog.domain.ProductRepository;

/**
 * Gestión de colecciones editoriales (FR-015). Toda escritura sube la generación {@code CATALOG} después del commit.
 * Un producto repetido o más de 50 productos se rechazan en la capa web; aquí se comprueba que existan.
 */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class CollectionAdminService {

	private static final String SLUG_UNIQUE_INDEX = "collections_slug_uk";

	private static final String UNKNOWN_MESSAGE = "La referencia no existe";

	private final CollectionRepository collections;

	private final CollectionProductRepository collectionProducts;

	private final ProductRepository products;

	private final CatalogCache catalogCache;

	private final Clock clock;

	public CollectionAdminService(CollectionRepository collections, CollectionProductRepository collectionProducts,
			ProductRepository products, CatalogCache catalogCache, Clock clock) {
		this.collections = collections;
		this.collectionProducts = collectionProducts;
		this.products = products;
		this.catalogCache = catalogCache;
		this.clock = clock;
	}

	/** Portadas que se muestran por colección en los listados. */
	public static final int LEAD_COVERS = 2;

	/** Total de productos (cualquier estado) y primeras portadas de una colección. */
	public record CollectionStats(long productCount, List<String> coverUrls) {

		public static final CollectionStats EMPTY = new CollectionStats(0, List.of());

		public CollectionStats {
			coverUrls = List.copyOf(coverUrls);
		}

	}

	/** Colección con sus productos (cualquier estado de publicación), en el orden fijado. */
	public record CollectionWithProducts(Collection collection, List<ProductHeader> products) {

		public CollectionWithProducts {
			products = List.copyOf(products);
		}

	}

	@Transactional(readOnly = true)
	public Page<Collection> list(@Nullable CollectionStatus status, Pageable pageable) {
		Pageable fixed = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
		return (status == null) ? this.collections.findAllOrdered(fixed)
				: this.collections.findAllByStatusOrdered(status, fixed);
	}

	/** Recuento y portadas de las colecciones dadas, en dos consultas; una colección sin productos no aparece. */
	@Transactional(readOnly = true)
	public Map<UUID, CollectionStats> statsOf(java.util.Collection<UUID> collectionIds) {
		if (collectionIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, List<String>> covers = new HashMap<>();
		this.collectionProducts.findLeadCovers(collectionIds, LEAD_COVERS)
			.forEach(row -> covers.computeIfAbsent(row.getCollectionId(), k -> new ArrayList<>()).add(row.getCoverUrl()));
		Map<UUID, CollectionStats> stats = new HashMap<>();
		this.collectionProducts.countByCollectionIds(collectionIds)
			.forEach(row -> stats.put(row.getCollectionId(),
					new CollectionStats(row.getTotal(), covers.getOrDefault(row.getCollectionId(), List.of()))));
		return stats;
	}

	@Transactional(readOnly = true)
	public CollectionWithProducts get(UUID id) {
		Collection collection = find(id);
		return new CollectionWithProducts(collection, headersInOrder(id));
	}

	public Collection create(String slug, String title, @Nullable String description, @Nullable String imageUrl,
			int position) {
		Instant now = this.clock.instant();
		Collection collection = Collection.create(slug, title, description, imageUrl, position, now);
		requireFreeSlug(slug, collection.getId());
		makeRoomAt(position, collection.getId(), now);
		this.catalogCache.invalidateAfterCommit();
		return save(collection);
	}

	public Collection update(UUID id, String slug, String title, @Nullable String description,
			@Nullable String imageUrl, int position) {
		Instant now = this.clock.instant();
		makeRoomAt(position, id, now);
		Collection collection = find(id);
		requireFreeSlug(slug, id);
		collection.update(slug, title, description, imageUrl, position, now);
		this.catalogCache.invalidateAfterCommit();
		return save(collection);
	}

	/**
	 * Mueve la colección a {@code position} en una sola transacción: si otra la ocupa, esa y las siguientes suben un
	 * puesto. Las posiciones siguen siendo únicas; mover a la que ya tiene no cambia nada.
	 */
	public Collection move(UUID id, int position) {
		Instant now = this.clock.instant();
		makeRoomAt(position, id, now);
		Collection collection = find(id);
		collection.moveTo(position, now);
		this.catalogCache.invalidateAfterCommit();
		return save(collection);
	}

	/** Bloquea los cambios de posición y, si otra colección ocupa {@code position}, coloca ahí a la indicada y desplaza al resto. */
	private void makeRoomAt(int position, UUID movingId, Instant now) {
		this.collections.lockPositions();
		if (this.collections.existsOtherAtPosition(position, movingId)) {
			this.collections.placeAndShift(position, movingId, now);
		}
	}

	public Collection changeStatus(UUID id, CollectionStatus status) {
		Collection collection = find(id);
		if (status == CollectionStatus.PUBLISHED && this.collectionProducts.findProductIdsInOrder(id).isEmpty()) {
			throw new CollectionWithoutProductsException();
		}
		collection.changeStatus(status, this.clock.instant());
		this.catalogCache.invalidateAfterCommit();
		return save(collection);
	}

	public void delete(UUID id) {
		Collection collection = find(id);
		this.catalogCache.invalidateAfterCommit();
		this.collections.delete(collection);
		this.collections.flush();
	}

	/** Reemplaza la lista completa y ordenada de productos; devuelve lo guardado. */
	public List<ProductHeader> replaceProducts(UUID id, List<UUID> productIds) {
		Collection collection = this.collections.findByIdForUpdate(id).orElseThrow(CatalogNotFoundException::new);
		Set<UUID> distinct = new HashSet<>(productIds);
		if (distinct.size() != productIds.size() || productIds.size() > Collection.MAX_PRODUCTS) {
			throw new IllegalArgumentException("productIds must be unique and at most " + Collection.MAX_PRODUCTS);
		}
		requireExisting(distinct);
		this.catalogCache.invalidateAfterCommit();
		collection.touch(this.clock.instant());
		this.collections.saveAndFlush(collection);
		this.collectionProducts.deleteAllByCollectionId(id);
		List<CollectionProduct> rows = IntStream.range(0, productIds.size())
			.mapToObj(index -> new CollectionProduct(id, productIds.get(index), index))
			.toList();
		this.collectionProducts.saveAllAndFlush(rows);
		return headersInOrder(id);
	}

	private Collection find(UUID id) {
		return this.collections.findById(id).orElseThrow(CatalogNotFoundException::new);
	}

	private void requireFreeSlug(String slug, UUID excludedId) {
		if (this.collections.existsBySlugAndIdNot(slug, excludedId)) {
			throw new CollectionSlugTakenException();
		}
	}

	private void requireExisting(Set<UUID> productIds) {
		if (productIds.isEmpty()) {
			return;
		}
		Set<UUID> existing = this.products.findHeadersByIdIn(productIds)
			.stream()
			.map(ProductHeader::id)
			.collect(Collectors.toSet());
		if (!existing.containsAll(productIds)) {
			throw new UnknownReferenceException(
					List.of(new UnknownReferenceException.FieldError("productIds", UNKNOWN_MESSAGE)));
		}
	}

	private List<ProductHeader> headersInOrder(UUID collectionId) {
		List<UUID> ids = this.collectionProducts.findProductIdsInOrder(collectionId);
		if (ids.isEmpty()) {
			return List.of();
		}
		Map<UUID, ProductHeader> byId = this.products.findHeadersByIdIn(ids)
			.stream()
			.collect(Collectors.toMap(ProductHeader::id, Function.identity()));
		List<ProductHeader> ordered = new ArrayList<>(ids.size());
		ids.forEach(productId -> ordered.add(byId.get(productId)));
		return ordered;
	}

	private Collection save(Collection collection) {
		try {
			return this.collections.saveAndFlush(collection);
		}
		catch (DataIntegrityViolationException e) {
			boolean slugTaken = ConstraintNames.of(e).filter(SLUG_UNIQUE_INDEX::equals).isPresent();
			throw slugTaken ? new CollectionSlugTakenException() : e;
		}
	}

}

package com.mangateca.api.catalog.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {

	/** Carga el producto con bloqueo de escritura: serializa los reemplazos concurrentes de su galería. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Product p where p.id = :id")
	Optional<Product> findByIdForUpdate(@Param("id") UUID id);

	boolean existsByAuthorsId(UUID authorId);

	boolean existsByGenresId(UUID genreId);

	boolean existsByPublisherId(UUID publisherId);

	boolean existsBySeriesId(UUID seriesId);

	/** Ids de los demás productos publicados de la serie, por número de volumen (R8). */
	@Query("select p.id from Product p where p.series.id = :seriesId and p.status = com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED and p.id <> :excludedId order by p.volumeNumber, p.id")
	List<UUID> findRelatedIdsBySeries(@Param("seriesId") UUID seriesId, @Param("excludedId") UUID excludedId,
			Limit limit);

	/** Ids de los demás productos publicados con alguno de los autores, del más reciente al más antiguo (R8). */
	@Query("select p.id from Product p where p.status = com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED and p.id <> :excludedId and exists (select 1 from p.authors a where a.id in :authorIds) order by p.firstPublishedAt desc, p.id")
	List<UUID> findRelatedIdsByAuthors(@Param("authorIds") Collection<UUID> authorIds,
			@Param("excludedId") UUID excludedId, Limit limit);

	/** Ids de los demás productos publicados con alguno de los géneros, del más reciente al más antiguo (R8). */
	@Query("select p.id from Product p where p.status = com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED and p.id <> :excludedId and exists (select 1 from p.genres g where g.id in :genreIds) order by p.firstPublishedAt desc, p.id")
	List<UUID> findRelatedIdsByGenres(@Param("genreIds") Collection<UUID> genreIds,
			@Param("excludedId") UUID excludedId, Limit limit);

	long countByAuthorsIdAndStatus(UUID authorId, PublicationStatus status);

	long countByPublisherIdAndStatus(UUID publisherId, PublicationStatus status);

	long countBySeriesIdAndStatus(UUID seriesId, PublicationStatus status);

	@EntityGraph(attributePaths = { "authors", "authorRoles", "genres", "publisher", "series" })
	Optional<Product> findWithDetailsById(UUID id);

	boolean existsByIsbnAndIdNot(Isbn isbn, UUID id);

	boolean existsBySeriesIdAndVolumeNumberAndIdNot(UUID seriesId, Integer volumeNumber, UUID id);

	@EntityGraph(attributePaths = { "authors", "publisher", "series" })
	List<Product> findAllByIdIn(Collection<UUID> ids);

	@EntityGraph(attributePaths = { "authors", "authorRoles", "genres", "publisher", "series" })
	Optional<Product> findWithDetailsByIdAndStatus(UUID id, PublicationStatus status);

	@EntityGraph(attributePaths = { "authors", "genres", "publisher", "series" })
	@Query("select p from Product p where p.series.id in :seriesIds and p.status = :status order by p.volumeNumber asc nulls last, p.id asc")
	List<Product> findAllWithDetailsBySeriesIdInAndStatus(@Param("seriesIds") Collection<UUID> seriesIds,
			@Param("status") PublicationStatus status);

	@EntityGraph(attributePaths = { "authors", "genres", "publisher", "series" })
	@Query("select p from Product p where p.series.id in :seriesIds order by p.volumeNumber asc nulls last, p.id asc")
	List<Product> findAllWithDetailsBySeriesIdIn(@Param("seriesIds") Collection<UUID> seriesIds);

	/** Títulos publicados de un autor por tipo, en una sola consulta. */
	@Query("select p.type as type, count(p) as count from Product p join p.authors a "
			+ "where a.id = :authorId and p.status = :status group by p.type")
	List<TypeCount> countTypesByAuthor(@Param("authorId") UUID authorId, @Param("status") PublicationStatus status);

	/** Títulos publicados de una editorial por tipo, en una sola consulta. */
	@Query("select p.type as type, count(p) as count from Product p "
			+ "where p.publisher.id = :publisherId and p.status = :status group by p.type")
	List<TypeCount> countTypesByPublisher(@Param("publisherId") UUID publisherId,
			@Param("status") PublicationStatus status);

	interface TypeCount {

		ProductType getType();

		long getCount();

	}

	interface IdCount {

		UUID getId();

		long getCount();

	}

	@Query("select p.publisher.id as id, count(p.id) as count from Product p where p.publisher.id in :ids group by p.publisher.id")
	List<IdCount> countByPublisherIds(@Param("ids") Collection<UUID> ids);

	@Query("select a.id as id, count(p.id) as count from Product p join p.authors a where a.id in :ids group by a.id")
	List<IdCount> countByAuthorIds(@Param("ids") Collection<UUID> ids);

	@Query("select g.id as id, count(p.id) as count from Product p join p.genres g where g.id in :ids group by g.id")
	List<IdCount> countByGenreIds(@Param("ids") Collection<UUID> ids);

	/** Proyección sin grafo de los productos existentes entre {@code ids} (fachada {@code CatalogProducts}). */
	@Query("select new com.mangateca.api.catalog.domain.ProductHeader(p.id, p.title, p.status, p.createdAt, p.coverUrl) "
			+ "from Product p where p.id in :ids")
	List<ProductHeader> findHeadersByIdIn(@Param("ids") Collection<UUID> ids);

	/** Proyección de venta sin grafo de los productos existentes entre {@code ids} (fachada {@code CatalogProducts}). */
	@Query("select new com.mangateca.api.catalog.domain.ProductSaleHeader(p.id, p.title, p.coverUrl, p.price, p.status) "
			+ "from Product p where p.id in :ids")
	List<ProductSaleHeader> findSaleInfoByIdIn(@Param("ids") Collection<UUID> ids);

	/** IDs de los productos en un estado (fachada {@code CatalogProducts}). */
	@Query("select p.id from Product p where p.status = :status")
	Set<UUID> findIdsByStatus(@Param("status") PublicationStatus status);

	/** Fija el umbral local de {@code pg_trgm.word_similarity_threshold} para el respaldo difuso (H16). */
	@Query(nativeQuery = true, value = "SELECT set_config('pg_trgm.word_similarity_threshold', '0.25', true)")
	String useFuzzyPrefilterThreshold();

	/**
	 * Página de productos en dos pasos: primero la página de IDs (orden y total en BD) y después las entidades con su
	 * grafo, reordenadas según la página de IDs. Sin IDs no hay segunda consulta.
	 */
	default Page<Product> findPage(Specification<Product> spec, Pageable pageable) {
		Page<ProductId> idsPage = findBy(spec, q -> q.as(ProductId.class).page(pageable));
		List<UUID> ids = idsPage.getContent().stream().map(ProductId::getId).toList();
		if (ids.isEmpty()) {
			return new PageImpl<>(List.of(), pageable, idsPage.getTotalElements());
		}
		Map<UUID, Product> byId = findAllByIdIn(ids).stream()
			.collect(Collectors.toMap(Product::getId, Function.identity()));
		List<Product> ordered = ids.stream().map(byId::get).toList();
		return new PageImpl<>(ordered, pageable, idsPage.getTotalElements());
	}

}

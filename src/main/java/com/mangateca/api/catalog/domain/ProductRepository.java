package com.mangateca.api.catalog.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {

	boolean existsByAuthorsId(UUID authorId);

	boolean existsByGenresId(UUID genreId);

	boolean existsByPublisherId(UUID publisherId);

	boolean existsBySeriesId(UUID seriesId);

	long countByAuthorsIdAndStatus(UUID authorId, PublicationStatus status);

	long countByPublisherIdAndStatus(UUID publisherId, PublicationStatus status);

	@EntityGraph(attributePaths = { "authors", "genres", "publisher", "series" })
	Optional<Product> findWithDetailsById(UUID id);

	boolean existsByIsbnAndIdNot(Isbn isbn, UUID id);

	boolean existsBySeriesIdAndVolumeNumberAndIdNot(UUID seriesId, Integer volumeNumber, UUID id);

	@EntityGraph(attributePaths = { "authors", "series" })
	List<Product> findAllByIdIn(Collection<UUID> ids);

	@EntityGraph(attributePaths = { "authors", "genres", "publisher", "series" })
	Optional<Product> findWithDetailsByIdAndStatus(UUID id, PublicationStatus status);

	/** Proyección sin grafo de los productos existentes entre {@code ids} (fachada {@code CatalogProducts}). */
	@Query("select new com.mangateca.api.catalog.domain.ProductHeader(p.id, p.title, p.status, p.createdAt) "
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

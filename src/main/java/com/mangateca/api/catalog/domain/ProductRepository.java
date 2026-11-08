package com.mangateca.api.catalog.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {

	boolean existsByAuthorsId(UUID authorId);

	boolean existsByGenresId(UUID genreId);

	boolean existsByPublisherId(UUID publisherId);

	boolean existsBySeriesId(UUID seriesId);

	@EntityGraph(attributePaths = { "authors", "genres", "publisher", "series" })
	Optional<Product> findWithDetailsById(UUID id);

	boolean existsByIsbnAndIdNot(Isbn isbn, UUID id);

	boolean existsBySeriesIdAndVolumeNumberAndIdNot(UUID seriesId, Integer volumeNumber, UUID id);

	@EntityGraph(attributePaths = { "authors", "series" })
	List<Product> findAllByIdIn(Collection<UUID> ids);

	@EntityGraph(attributePaths = { "authors", "genres", "publisher", "series" })
	Optional<Product> findWithDetailsByIdAndStatus(UUID id, PublicationStatus status);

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

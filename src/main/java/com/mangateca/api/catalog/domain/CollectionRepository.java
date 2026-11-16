package com.mangateca.api.catalog.domain;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CollectionRepository extends JpaRepository<Collection, UUID> {

	/** Carga la colección con bloqueo de escritura: serializa los reemplazos concurrentes de su lista de productos. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from CatalogCollection c where c.id = :id")
	Optional<Collection> findByIdForUpdate(@Param("id") UUID id);

	Optional<Collection> findBySlugAndStatus(String slug, CollectionStatus status);

	/** Otra colección usa el slug (el propio registro se excluye al editar). */
	@Query("select count(c) > 0 from CatalogCollection c where c.slug = :slug and c.id <> :excludedId")
	boolean existsBySlugAndIdNot(@Param("slug") String slug, @Param("excludedId") UUID excludedId);

	/** Colecciones publicadas por posición y slug (R10); el orden va en la consulta, no en el {@code Pageable}. */
	@Query(value = "select c from CatalogCollection c where c.status = com.mangateca.api.catalog.domain.CollectionStatus.PUBLISHED order by c.position, c.slug",
			countQuery = "select count(c) from CatalogCollection c where c.status = com.mangateca.api.catalog.domain.CollectionStatus.PUBLISHED")
	Page<Collection> findPublished(Pageable pageable);

	/** Todas las colecciones, de cualquier estado, por posición y slug. */
	@Query(value = "select c from CatalogCollection c order by c.position, c.slug",
			countQuery = "select count(c) from CatalogCollection c")
	Page<Collection> findAllOrdered(Pageable pageable);

	@Query(value = "select c from CatalogCollection c where c.status = :status order by c.position, c.slug",
			countQuery = "select count(c) from CatalogCollection c where c.status = :status")
	Page<Collection> findAllByStatusOrdered(@Param("status") CollectionStatus status, Pageable pageable);

}

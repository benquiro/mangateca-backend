package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;

public interface CollectionRepository extends JpaRepository<Collection, UUID> {

	/** Carga la colección con bloqueo de escritura: serializa los reemplazos concurrentes de su lista de productos. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from CatalogCollection c where c.id = :id")
	Optional<Collection> findByIdForUpdate(@Param("id") UUID id);

	/**
	 * Serializa hasta el fin de la transacción todo cambio de posiciones: así dos movimientos o altas simultáneas no
	 * se pisan y la restricción única nunca llega a saltar.
	 */
	@Query(nativeQuery = true,
			value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended('collections.position', 0))) AS locked")
	int lockPositions();

	/** Otra colección (no {@code excludedId}) ocupa la posición. */
	@Query("select count(c) > 0 from CatalogCollection c where c.position = :position and c.id <> :excludedId")
	boolean existsOtherAtPosition(@Param("position") int position, @Param("excludedId") UUID excludedId);

	/**
	 * Coloca {@code movingId} en {@code position} y sube un puesto a todas las demás desde esa posición, en una sola
	 * sentencia: la restricción única es diferible y se comprueba al final de la sentencia, así que la propia
	 * colección libera su posición antigua en el mismo momento en que otra la ocupa. Si {@code movingId} aún no existe
	 * (alta), solo desplaza a las demás.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			UPDATE collections
			SET position = CASE WHEN id = :movingId THEN :position ELSE position + 1 END,
			    version = version + 1, updated_at = :now
			WHERE id = :movingId OR position >= :position""")
	int placeAndShift(@Param("position") int position, @Param("movingId") UUID movingId, @Param("now") Instant now);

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

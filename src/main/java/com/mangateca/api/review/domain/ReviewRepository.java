package com.mangateca.api.review.domain;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Reseñas. Toda escritura bloquea la reseña antes ({@code FOR UPDATE}, research R11). Las consultas de lectura de cada
 * historia se añaden junto a su servicio.
 */
public interface ReviewRepository extends JpaRepository<Review, UUID>, JpaSpecificationExecutor<Review> {

	boolean existsByAuthorIdAndProductId(UUID authorId, UUID productId);

	/** Reseñas del autor en cualquier estado. */
	long countByAuthorId(UUID authorId);

	/** Reseña del autor bloqueada para escritura; la de otro autor no se encuentra. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Review r where r.id = :id and r.authorId = :authorId")
	Optional<Review> findOwnForUpdate(@Param("id") UUID id, @Param("authorId") UUID authorId);

	/** Reseña bloqueada para escritura, sin filtrar por autor (moderación). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Review r where r.id = :id")
	Optional<Review> findForUpdate(@Param("id") UUID id);

	/** Página de reseñas de un producto en un estado; el orden lo trae el {@link Pageable}. */
	Page<Review> findByProductIdAndStatus(UUID productId, ReviewStatus status, Pageable pageable);

	Page<Review> findByProductIdAndStatusAndRating(UUID productId, ReviewStatus status, int rating,
			Pageable pageable);

	/** Reseñas del autor en cualquier estado; el orden lo trae el {@link Pageable}. */
	Page<Review> findByAuthorId(UUID authorId, Pageable pageable);

	/** IDs de los productos que el autor ya reseñó, en cualquier estado de la reseña. */
	@Query("select r.productId from Review r where r.authorId = :authorId")
	Set<UUID> findProductIdsByAuthorId(@Param("authorId") UUID authorId);

	/** Producto de cada reseña existente entre {@code ids}, en cualquier estado: pares {@code [reviewId, productId]}. */
	@Query("select r.id, r.productId from Review r where r.id in :ids")
	List<Object[]> findProductIdsByIdIn(@Param("ids") Collection<UUID> ids);

	/** Conteo de reseñas visibles por producto y estrellas, en una sola consulta (research R2, R13). */
	@Query("""
			select new com.mangateca.api.review.domain.RatingCountRow(r.productId, r.rating, count(r))
			from Review r
			where r.status = com.mangateca.api.review.domain.ReviewStatus.VISIBLE and r.productId in :productIds
			group by r.productId, r.rating""")
	List<RatingCountRow> countVisibleByProductIdIn(@Param("productIds") Collection<UUID> productIds);

	/** Total y suma de estrellas de las reseñas visibles de un producto; sin reseñas devuelve 0 y 0. */
	@Query("""
			select new com.mangateca.api.review.domain.RatingTotals(count(r), coalesce(sum(r.rating), 0))
			from Review r
			where r.status = com.mangateca.api.review.domain.ReviewStatus.VISIBLE and r.productId = :productId""")
	RatingTotals totalsVisible(@Param("productId") UUID productId);

	/** Serializa hasta el fin de la transacción las recalculaciones de agregado de un mismo producto. */
	@Query(nativeQuery = true,
			value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(CAST(:productId AS text), 0))) AS locked")
	int lockProductAggregate(@Param("productId") UUID productId);

}

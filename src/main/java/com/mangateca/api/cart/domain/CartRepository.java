package com.mangateca.api.cart.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartRepository extends JpaRepository<Cart, UUID> {

	/**
	 * Crea el carrito vacío del cliente si no existe; idempotente y seguro ante dos primeros agregados simultáneos (el
	 * segundo espera al índice único y no hace nada). Sin {@code @Transactional}: corre en la transacción del servicio.
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO carts (id, customer_id, created_at, updated_at)
			VALUES (:id, :customerId, :now, :now)
			ON CONFLICT (customer_id) DO NOTHING""")
	int insertIfAbsent(@Param("id") UUID id, @Param("customerId") UUID customerId, @Param("now") Instant now);

	/**
	 * Carrito del cliente bloqueado ({@code SELECT … FOR UPDATE}) para serializar sus escrituras (research R5). Sin
	 * {@code fetch join}: PostgreSQL no admite {@code FOR UPDATE} en el lado nulo de un {@code LEFT JOIN}.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Cart> findByCustomerId(UUID customerId);

	/** Carrito del cliente con sus líneas en una sola sentencia, sin bloqueo (lectura). */
	@EntityGraph(attributePaths = "items")
	@Query("select c from Cart c where c.customerId = :customerId")
	Optional<Cart> findWithItemsByCustomerId(@Param("customerId") UUID customerId);

	/**
	 * Elimina hasta {@code batchSize} carritos de cliente cuya última actividad es anterior a {@code cutoff} (en
	 * cascada). Los de invitado tienen su propia regla ({@link #deleteExpiredGuestBatch}).
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			DELETE FROM carts
			WHERE id IN (SELECT id FROM carts WHERE customer_id IS NOT NULL AND updated_at < :cutoff LIMIT :batchSize)""")
	int deleteInactiveBeforeBatch(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);

	/**
	 * Crea el carrito vacío de un invitado. La credencial es aleatoria y única, así que no hay conflicto posible; sin
	 * {@code @Transactional}: corre en la transacción del servicio.
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO carts (id, guest_token_hash, created_at, updated_at, last_activity_at)
			VALUES (:id, :hash, :now, :now, :now)""")
	int insertGuest(@Param("id") UUID id, @Param("hash") String hash, @Param("now") Instant now);

	/** Carrito de invitado bloqueado ({@code SELECT … FOR UPDATE}) para serializar sus escrituras y la fusión. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from Cart c where c.guestTokenHash = :hash")
	Optional<Cart> findByGuestTokenHashForUpdate(@Param("hash") String hash);

	/** Carrito de invitado con sus líneas en una sola sentencia, sin bloqueo (lectura). */
	@EntityGraph(attributePaths = "items")
	@Query("select c from Cart c where c.guestTokenHash = :hash")
	Optional<Cart> findWithItemsByGuestTokenHash(@Param("hash") String hash);

	/**
	 * Elimina hasta {@code batchSize} carritos de invitado con la última actividad en {@code cutoff} o antes (en
	 * cascada), la misma frontera con la que {@link Cart#isExpiredAt} los trata como inexistentes.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			DELETE FROM carts
			WHERE id IN (SELECT id FROM carts
			             WHERE guest_token_hash IS NOT NULL AND last_activity_at <= :cutoff LIMIT :batchSize)""")
	int deleteExpiredGuestBatch(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);

}

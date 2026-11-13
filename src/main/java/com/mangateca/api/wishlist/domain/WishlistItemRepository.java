package com.mangateca.api.wishlist.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WishlistItemRepository extends JpaRepository<WishlistItem, WishlistItemId> {

	/**
	 * Bloqueo consultivo hasta el fin de la transacción: serializa las altas del mismo cliente para que el límite de
	 * {@link WishlistItem#MAX_ITEMS} no se supere (R8). {@code pg_advisory_xact_lock} devuelve {@code void}, que Hibernate
	 * no sabe leer; la consulta envuelve la llamada para devolver un entero.
	 */
	@Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(:key)) AS locked", nativeQuery = true)
	int lockCustomer(@Param("key") long key);

	long countByIdCustomerId(UUID customerId);

	/** Alta idempotente: si el par ya existe no cambia nada (conserva el {@code added_at} original). */
	@Modifying
	@Query(value = "INSERT INTO wishlist_items (customer_id, product_id, added_at) "
			+ "VALUES (:customerId, :productId, :addedAt) ON CONFLICT (customer_id, product_id) DO NOTHING",
			nativeQuery = true)
	int insertIfAbsent(@Param("customerId") UUID customerId, @Param("productId") UUID productId,
			@Param("addedAt") Instant addedAt);

	@Modifying
	@Query("delete from WishlistItem w where w.id.customerId = :customerId and w.id.productId = :productId")
	int deleteByCustomerAndProduct(@Param("customerId") UUID customerId, @Param("productId") UUID productId);

	/** Página del cliente, de la más reciente a la más antigua; el orden es el de la consulta, no el del {@code Pageable}. */
	@Query(value = "select w from WishlistItem w where w.id.customerId = :customerId "
			+ "order by w.addedAt desc, w.id.productId desc",
			countQuery = "select count(w) from WishlistItem w where w.id.customerId = :customerId")
	Page<WishlistItem> findPageByCustomer(@Param("customerId") UUID customerId, Pageable pageable);

	@Query("select w.id.productId from WishlistItem w "
			+ "where w.id.customerId = :customerId and w.id.productId in :productIds")
	List<UUID> findProductIdsIn(@Param("customerId") UUID customerId,
			@Param("productIds") Collection<UUID> productIds);

}

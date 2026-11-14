package com.mangateca.api.wishlist.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RestockAlertRepository extends JpaRepository<RestockAlert, UUID> {

	/**
	 * Un aviso por cada cliente que desea el producto, en una sola sentencia e idempotente: la única
	 * {@code (customer_id, product_id, stock_version)} descarta lo ya generado (FR-011, R4). Devuelve los clientes con
	 * aviso nuevo (feature 012: son los candidatos al correo); en un reintento del evento devuelve vacío.
	 */
	@Query(value = "INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read) "
			+ "SELECT gen_random_uuid(), w.customer_id, w.product_id, :stockVersion, :occurredAt, false "
			+ "FROM wishlist_items w WHERE w.product_id = :productId "
			+ "ON CONFLICT (customer_id, product_id, stock_version) DO NOTHING RETURNING customer_id", nativeQuery = true)
	List<UUID> insertForWishers(@Param("productId") UUID productId, @Param("stockVersion") long stockVersion,
			@Param("occurredAt") Instant occurredAt);

	/** Página del cliente, del más reciente al más antiguo; el orden es el de la consulta. */
	@Query(value = "select a from RestockAlert a where a.customerId = :customerId order by a.createdAt desc, a.id desc",
			countQuery = "select count(a) from RestockAlert a where a.customerId = :customerId")
	Page<RestockAlert> findPageByCustomer(@Param("customerId") UUID customerId, Pageable pageable);

	long countByCustomerIdAndReadFalse(UUID customerId);

	/** Marca el aviso del cliente como leído; un aviso ya leído también cuenta 1 fila, uno ajeno o inexistente 0. */
	@Modifying
	@Query("update RestockAlert a set a.read = true where a.id = :id and a.customerId = :customerId")
	int markRead(@Param("id") UUID id, @Param("customerId") UUID customerId);

	@Modifying
	@Query("update RestockAlert a set a.read = true where a.customerId = :customerId and a.read = false")
	int markAllRead(@Param("customerId") UUID customerId);

}

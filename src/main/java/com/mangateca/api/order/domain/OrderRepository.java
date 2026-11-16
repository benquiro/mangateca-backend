package com.mangateca.api.order.domain;

import jakarta.persistence.LockModeType;
import com.mangateca.api.order.ReceivedProduct;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Órdenes. Toda escritura bloquea la orden antes ({@code FOR UPDATE}, research R9). Los listados reciben un
 * {@link Pageable} con orden {@code createdAt DESC, id DESC} y no cargan colecciones (research R12). El listado
 * administrativo filtra con {@link OrderSpecifications} (research R8 de la 008).
 */
public interface OrderRepository extends JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {

	/** Orden del cliente bloqueada para escritura; la de otro cliente no se encuentra. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from CustomerOrder o where o.id = :id and o.customerId = :customerId")
	Optional<Order> findCustomerOrderForUpdate(@Param("id") UUID id, @Param("customerId") UUID customerId);

	/** Orden bloqueada para escritura, sin filtrar por cliente (administración y expiración). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from CustomerOrder o where o.id = :id")
	Optional<Order> findForUpdate(@Param("id") UUID id);

	/** Orden del cliente sin bloqueo (lectura); la de otro cliente no se encuentra. */
	@Query("select o from CustomerOrder o where o.id = :id and o.customerId = :customerId")
	Optional<Order> findCustomerOrder(@Param("id") UUID id, @Param("customerId") UUID customerId);

	Page<Order> findByCustomerId(UUID customerId, Pageable pageable);

	long countByCustomerId(UUID customerId);

	boolean existsByIdAndCustomerId(UUID id, UUID customerId);

	Page<Order> findByCustomerIdAndStatus(UUID customerId, OrderStatus status, Pageable pageable);

	/** IDs de órdenes pendientes con el plazo vencido en {@code now}, de la más antigua a la más nueva (research R7). */
	@Query("""
			select o.id from CustomerOrder o
			where o.status = com.mangateca.api.order.domain.OrderStatus.PENDING_PAYMENT and o.paymentDeadline <= :now
			order by o.paymentDeadline""")
	List<UUID> findExpiredIds(@Param("now") Instant now, Limit limit);

	/** Indica si el cliente tiene una orden {@code DELIVERED} con una línea de ese producto (feature 023). */
	@Query("""
			select count(o) > 0 from CustomerOrder o join o.lines l
			where o.customerId = :customerId
			and o.status = com.mangateca.api.order.domain.OrderStatus.DELIVERED
			and l.productId = :productId""")
	boolean existsDeliveredWithProduct(@Param("customerId") UUID customerId, @Param("productId") UUID productId);

	/** Productos recibidos por el cliente con el instante de su entrega más reciente (feature 023). */
	@Query("""
			select new com.mangateca.api.order.ReceivedProduct(l.productId, max(h.changedAt))
			from CustomerOrder o join o.lines l join o.statusHistory h
			where o.customerId = :customerId
			and o.status = com.mangateca.api.order.domain.OrderStatus.DELIVERED
			and h.status = com.mangateca.api.order.domain.OrderStatus.DELIVERED
			group by l.productId""")
	List<ReceivedProduct> findReceivedProducts(@Param("customerId") UUID customerId);

}

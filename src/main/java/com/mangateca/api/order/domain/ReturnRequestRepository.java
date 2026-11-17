package com.mangateca.api.order.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Solicitudes de devolución (feature 034, R16). Las consultas traen las líneas de todas las solicitudes pedidas en una
 * sola consulta; el título y el precio de cada línea salen de {@link #findOrderLines}, también en una consulta.
 */
public interface ReturnRequestRepository extends JpaRepository<ReturnRequest, UUID> {

	/** Solicitudes de la orden, de la más antigua a la más reciente, con sus líneas. */
	@Query("""
			select distinct r from ReturnRequest r left join fetch r.lines
			where r.orderId = :orderId order by r.createdAt, r.id""")
	List<ReturnRequest> findByOrderIdWithLines(@Param("orderId") UUID orderId);

	/** Solicitud con sus líneas. */
	@Query("select r from ReturnRequest r left join fetch r.lines where r.id = :id")
	Optional<ReturnRequest> findByIdWithLines(@Param("id") UUID id);

	/** Solicitud bloqueada para escritura, con sus líneas. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from ReturnRequest r where r.id = :id")
	Optional<ReturnRequest> findForUpdate(@Param("id") UUID id);

	/** Solicitudes con sus líneas, para completar una página ya consultada. */
	@Query("""
			select distinct r from ReturnRequest r left join fetch r.lines
			where r.id in :ids order by r.createdAt desc, r.id desc""")
	List<ReturnRequest> findAllByIdWithLines(@Param("ids") Collection<UUID> ids);

	Page<ReturnRequest> findByStatus(ReturnStatus status, Pageable pageable);

	/** Unidades por línea de la orden ya incluidas en solicitudes que no están {@code REJECTED}. */
	@Query("""
			select new com.mangateca.api.order.domain.CommittedUnits(l.orderLineId, sum(l.quantity))
			from ReturnRequest r join r.lines l
			where r.orderId = :orderId and r.status <> com.mangateca.api.order.domain.ReturnStatus.REJECTED
			group by l.orderLineId""")
	List<CommittedUnits> findCommittedUnits(@Param("orderId") UUID orderId);

	/** Líneas de orden por id (título y precio congelados) para publicar solicitudes sin una consulta por línea. */
	@Query("select l from OrderLine l where l.id in :ids")
	List<OrderLine> findOrderLines(@Param("ids") Collection<UUID> ids);

	interface ReturnOrderMetadata {

		UUID getOrderId();

		UUID getCustomerId();

		String getCustomerEmail();

		String getRecipientName();

		@Nullable Instant getDeliveredAt();

	}

	@Query("""
			select o.id as orderId, o.customerId as customerId, o.customerEmail as customerEmail,
			       o.shippingAddress.recipient as recipientName,
			       (select max(h.changedAt) from OrderStatusChange h
			        where h.order = o and h.status = com.mangateca.api.order.domain.OrderStatus.DELIVERED) as deliveredAt
			from CustomerOrder o
			where o.id in :orderIds""")
	List<ReturnOrderMetadata> findOrderMetadata(@Param("orderIds") Collection<UUID> orderIds);

}

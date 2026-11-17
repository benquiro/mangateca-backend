package com.mangateca.api.order.application.lifecycle;

import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderLineCovers;
import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El cliente cancela su orden pendiente y el stock vuelve (US4). La orden se bloquea ({@code FOR UPDATE}) antes de
 * cualquier comprobación, así que una cancelación y un pago o una expiración concurrentes se serializan (research R6,
 * R7).
 * <p>
 * Invariante: {@link OrderStatusConflictException} está en {@code noRollbackFor} porque solo se lanza con la orden sin
 * cambios o expirada con su stock liberado, y esa expiración debe persistir (FR-014).
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class OrderCancellationService {

	private final OrderRepository orderRepository;

	private final InventoryReservations inventoryReservations;

	private final Clock clock;

	private final OrderMetrics metrics;

	private final OrderLineCovers lineCovers;

	public OrderCancellationService(OrderRepository orderRepository, InventoryReservations inventoryReservations,
			Clock clock, OrderMetrics metrics, OrderLineCovers lineCovers) {
		this.lineCovers = lineCovers;
		this.orderRepository = orderRepository;
		this.inventoryReservations = inventoryReservations;
		this.clock = clock;
		this.metrics = metrics;
	}

	/**
	 * Cancela la orden con motivo {@code CUSTOMER} y devuelve su stock.
	 * @throws OrderNotFoundException si la orden no existe o es de otro cliente
	 * @throws OrderStatusConflictException si el plazo venció (la orden expira) o la orden no está pendiente
	 */
	@Transactional(noRollbackFor = OrderStatusConflictException.class)
	public OrderDetail cancel(UUID customerId, UUID orderId) {
		Order order = orderRepository.findCustomerOrderForUpdate(orderId, customerId)
			.orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		if (order.isPaymentOverdue(now)) {
			order.cancel(CancellationReason.EXPIRED, now);
			inventoryReservations.release(order.getId(), order.quantitiesByProduct());
			metrics.cancelled(CancellationReason.EXPIRED);
			throw new OrderStatusConflictException();
		}
		if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
			throw new OrderStatusConflictException();
		}
		order.cancel(CancellationReason.CUSTOMER, now);
		inventoryReservations.release(order.getId(), order.quantitiesByProduct());
		metrics.cancelled(CancellationReason.CUSTOMER);
		return lineCovers.apply(OrderDetail.of(order));
	}

}

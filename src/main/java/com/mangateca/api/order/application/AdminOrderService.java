package com.mangateca.api.order.application;

import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.OrderTransitionException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestión de órdenes por el administrador (US6): listado y detalle de todas las órdenes y avance del despacho
 * {@code PAID → SHIPPED → DELIVERED}. El cambio de estado bloquea la orden ({@code FOR UPDATE}) antes de comprobarla,
 * igual que toda escritura de órdenes (research R9).
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminOrderService {

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

	private final OrderRepository orderRepository;

	private final Clock clock;

	public AdminOrderService(OrderRepository orderRepository, Clock clock) {
		this.orderRepository = orderRepository;
		this.clock = clock;
	}

	/** Órdenes de todos los clientes, de la más reciente a la más antigua, opcionalmente filtradas por estado. */
	@Transactional(readOnly = true)
	public Page<OrderSummary> list(@Nullable OrderStatus status, int page, int size) {
		PageRequest pageable = PageRequest.of(page, size, NEWEST_FIRST);
		return (status == null ? orderRepository.findAll(pageable) : orderRepository.findByStatus(status, pageable))
			.map(OrderSummary::of);
	}

	/**
	 * Detalle de cualquier orden.
	 * @throws OrderNotFoundException si no existe
	 */
	@Transactional(readOnly = true)
	public OrderDetail get(UUID orderId) {
		return orderRepository.findById(orderId).map(OrderDetail::of).orElseThrow(OrderNotFoundException::new);
	}

	/**
	 * Avanza el despacho: {@code SHIPPED} desde {@code PAID} o {@code DELIVERED} desde {@code SHIPPED}.
	 * @throws OrderNotFoundException si la orden no existe
	 * @throws OrderStatusConflictException si la transición no está permitida desde el estado vigente (la orden no
	 * cambia)
	 * @throws IllegalArgumentException si {@code target} no es {@code SHIPPED} ni {@code DELIVERED} (el controlador ya
	 * lo valida)
	 */
	@Transactional
	public OrderDetail changeStatus(UUID orderId, OrderStatus target) {
		Order order = orderRepository.findForUpdate(orderId).orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		try {
			switch (target) {
				case SHIPPED -> order.ship(now);
				case DELIVERED -> order.deliver(now);
				default -> throw new IllegalArgumentException("Estado destino no admitido: " + target);
			}
		}
		catch (OrderTransitionException ex) {
			throw new OrderStatusConflictException();
		}
		return OrderDetail.of(order);
	}

}

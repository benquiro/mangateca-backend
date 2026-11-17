package com.mangateca.api.order.application.query;

import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderLineCovers;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderSummary;
import com.mangateca.api.order.application.returns.ReturnRequestView;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.ReturnRequestRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Historial de órdenes del cliente (US3). Solo lee: una orden pendiente con el plazo vencido se muestra
 * {@code PENDING_PAYMENT} hasta que el job o una escritura la expire (research R7).
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
@Transactional(readOnly = true)
public class OrderQueryService {

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

	private final OrderRepository orderRepository;

	private final ReturnRequestRepository returnRequestRepository;

	private final com.mangateca.api.order.application.returns.ReturnRequestViews returnRequestViews;

	private final OrderLineCovers lineCovers;

	public OrderQueryService(OrderRepository orderRepository, ReturnRequestRepository returnRequestRepository,
			com.mangateca.api.order.application.returns.ReturnRequestViews returnRequestViews,
			OrderLineCovers lineCovers) {
		this.lineCovers = lineCovers;
		this.orderRepository = orderRepository;
		this.returnRequestRepository = returnRequestRepository;
		this.returnRequestViews = returnRequestViews;
	}

	/** Órdenes del cliente, de la más reciente a la más antigua, opcionalmente filtradas por estado. */
	public Page<OrderSummary> list(UUID customerId, @Nullable OrderStatus status, int page, int size) {
		PageRequest pageable = PageRequest.of(page, size, NEWEST_FIRST);
		return (status == null ? orderRepository.findByCustomerId(customerId, pageable)
				: orderRepository.findByCustomerIdAndStatus(customerId, status, pageable))
			.map(OrderSummary::of);
	}

	/**
	 * Detalle de una orden propia con líneas, historial, intentos y solicitudes de devolución (1 consulta más).
	 * @throws OrderNotFoundException si no existe o es de otro cliente
	 */
	public OrderDetail get(UUID customerId, UUID orderId) {
		Order order = orderRepository.findCustomerOrder(orderId, customerId).orElseThrow(OrderNotFoundException::new);
		List<ReturnRequestView> returnRequests = returnRequestViews
			.ofForCustomer(returnRequestRepository.findByOrderIdWithLines(orderId));
		return this.lineCovers.apply(OrderDetail.of(order).withReturnRequests(returnRequests));
	}

}

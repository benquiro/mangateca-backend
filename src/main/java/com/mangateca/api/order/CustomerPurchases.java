package com.mangateca.api.order;

import com.mangateca.api.order.domain.OrderRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code order}, consumida por {@code review}: lecturas de las compras entregadas de un
 * cliente, siempre como records y nunca como entidades.
 */
@Service
@Transactional(readOnly = true)
public class CustomerPurchases {

	private final OrderRepository orderRepository;

	public CustomerPurchases(OrderRepository orderRepository) {
		this.orderRepository = orderRepository;
	}

	/** Indica si el cliente tiene al menos una orden {@code DELIVERED} que contiene el producto. */
	public boolean hasReceived(UUID customerId, UUID productId) {
		return orderRepository.existsDeliveredWithProduct(customerId, productId);
	}

	/** Indica si el cliente es propietario de la orden indicada. */
	public boolean ownsOrder(UUID customerId, UUID orderId) {
		return orderRepository.existsByIdAndCustomerId(orderId, customerId);
	}

	/** Productos recibidos por el cliente, uno por producto, con la entrega más reciente; sin orden garantizado. */
	public List<ReceivedProduct> findReceivedProducts(UUID customerId) {
		return orderRepository.findReceivedProducts(customerId);
	}

}

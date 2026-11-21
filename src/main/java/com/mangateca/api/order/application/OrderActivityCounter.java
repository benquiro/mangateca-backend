package com.mangateca.api.order.application;

import com.mangateca.api.identity.UserActivityCounter;
import com.mangateca.api.order.domain.OrderRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Pedidos de una cuenta, en cualquier estado, para su detalle administrativo. */
@Component
@Transactional(readOnly = true)
class OrderActivityCounter implements UserActivityCounter {

	private final OrderRepository orders;

	OrderActivityCounter(OrderRepository orders) {
		this.orders = orders;
	}

	@Override
	public Metric metric() {
		return Metric.ORDERS;
	}

	@Override
	public long countFor(UUID userId) {
		return this.orders.countByCustomerId(userId);
	}

}

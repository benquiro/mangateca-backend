package com.mangateca.api.order.application.reporting;

import java.util.List;

/** Conteos de órdenes pendientes y las que más esperan (FR-015, FR-016). */
public record PendingOrdersSummary(long paidCount, long pendingPaymentCount, long totalCount,
		List<PendingOrder> orders) {

	/** Máximo de órdenes que lista el informe. */
	public static final int MAX_ORDERS = 10;

	public PendingOrdersSummary {
		if (paidCount < 0 || pendingPaymentCount < 0 || totalCount != paidCount + pendingPaymentCount) {
			throw new IllegalArgumentException("conteos de pendientes incoherentes");
		}
		if (orders.size() > MAX_ORDERS) {
			throw new IllegalArgumentException("máximo " + MAX_ORDERS + " órdenes");
		}
		orders = List.copyOf(orders);
	}

}

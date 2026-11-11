package com.mangateca.api.order.domain;

/** Estado de una orden (FR-016, research R9). {@code DELIVERED} y {@code CANCELLED} son finales. */
public enum OrderStatus {

	PENDING_PAYMENT, PAID, SHIPPED, DELIVERED, CANCELLED;

	/** Indica si la orden puede pasar de este estado a {@code target}. */
	public boolean canTransitionTo(OrderStatus target) {
		return switch (this) {
			case PENDING_PAYMENT -> target == PAID || target == CANCELLED;
			case PAID -> target == SHIPPED;
			case SHIPPED -> target == DELIVERED;
			case DELIVERED, CANCELLED -> false;
		};
	}

}

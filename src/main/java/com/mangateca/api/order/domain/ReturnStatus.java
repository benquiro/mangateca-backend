package com.mangateca.api.order.domain;

/**
 * Estado de una solicitud de devolución (data-model §order). {@code ACCEPTED} significa «esperando recepción». Solo
 * {@code REJECTED} libera las unidades que la solicitud incluía.
 */
public enum ReturnStatus {

	PENDING, ACCEPTED, REJECTED, REFUNDED, REFUND_FAILED;

	/** Indica si una solicitud en este estado sigue ocupando las unidades de sus líneas (FR-025). */
	public boolean commitsUnits() {
		return this != REJECTED;
	}

}

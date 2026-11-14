package com.mangateca.api.order.domain;

/** Agrupación de la serie de ventas con el máximo de días del rango que admite cada una (FR-007, FR-009). */
public enum SalesGrouping {

	DAY(366), WEEK(1096), MONTH(1096);

	private final int maxDays;

	SalesGrouping(int maxDays) {
		this.maxDays = maxDays;
	}

	/** Máximo de días del rango, con ambos extremos incluidos. */
	public int maxDays() {
		return maxDays;
	}

}

package com.mangateca.api.inventory.domain;

/** El ajuste dejaría el stock bajo cero. Sin estado HTTP: la aplicación la traduce (research R11). */
public class InsufficientStockException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public InsufficientStockException() {
		super("El ajuste dejaría el stock bajo cero.");
	}

}

package com.mangateca.api.inventory.domain;

/**
 * Motivo de un movimiento de stock (research R8). Los tres primeros vienen de un ajuste del administrador
 * ({@link AdjustmentReason}); {@code ORDER} resta al crear una orden y {@code RELEASE} suma al cancelarla o
 * expirarla, ambos sin administrador autor.
 */
public enum MovementReason {

	RESTOCK, CORRECTION, LOSS, ORDER, RELEASE;

	/** Motivo del movimiento que produce un ajuste del administrador. */
	public static MovementReason of(AdjustmentReason reason) {
		return switch (reason) {
			case RESTOCK -> RESTOCK;
			case CORRECTION -> CORRECTION;
			case LOSS -> LOSS;
		};
	}

}

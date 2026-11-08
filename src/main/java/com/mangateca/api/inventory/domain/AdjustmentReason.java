package com.mangateca.api.inventory.domain;

/** Motivo de un ajuste de stock; cada uno admite un signo de {@code delta} (FR-005). */
public enum AdjustmentReason {

	/** Reposición: solo suma. */
	RESTOCK,

	/** Corrección de inventario: suma o resta. */
	CORRECTION,

	/** Pérdida o merma: solo resta. */
	LOSS;

	/** Indica si el motivo admite el signo de {@code delta}; nunca acepta 0. */
	public boolean accepts(int delta) {
		return switch (this) {
			case RESTOCK -> delta > 0;
			case CORRECTION -> delta != 0;
			case LOSS -> delta < 0;
		};
	}

}

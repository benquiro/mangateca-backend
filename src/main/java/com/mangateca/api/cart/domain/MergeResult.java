package com.mangateca.api.cart.domain;

import java.util.List;
import java.util.UUID;

/**
 * Resultado de absorber un carrito de invitado en el de un cliente: las líneas cuya cantidad se recortó o que se
 * omitieron (FR-018). Una línea que se fusionó sin ajuste no aparece.
 *
 * @param adjustedLines un elemento por línea del invitado que no se pudo sumar completa
 */
public record MergeResult(List<AdjustedLine> adjustedLines) {

	public MergeResult {
		adjustedLines = List.copyOf(adjustedLines);
	}

	/** Motivo por el que una línea no se sumó completa. */
	public enum Reason {

		/** La cantidad resultante superaba el máximo de unidades por línea. */
		LINE_MAXIMUM,

		/** La cantidad resultante superaba el stock vigente. */
		STOCK,

		/** El carrito del cliente ya tenía el máximo de productos distintos. */
		CART_FULL,

		/** El producto está agotado o no es vendible: la línea se omitió. */
		UNAVAILABLE

	}

	/**
	 * Una línea ajustada.
	 *
	 * @param productId producto de la línea
	 * @param requestedQuantity unidades que quedarían sin límites (las del cliente más las del invitado)
	 * @param resultingQuantity unidades que quedaron en esa línea del carrito del cliente; {@code 0} si no existe
	 * @param reason motivo del ajuste
	 */
	public record AdjustedLine(UUID productId, int requestedQuantity, int resultingQuantity, Reason reason) {
	}

}

package com.mangateca.api.cart.domain;

/**
 * Regla del carrito incumplida. Sin dependencias de HTTP: la capa de aplicación traduce cada variante a su respuesta.
 * Los mensajes son constantes y nunca incluyen stock ni valores del usuario.
 */
public abstract sealed class CartRuleViolation extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private CartRuleViolation(String message) {
		super(message);
	}

	/** La cantidad de la línea quedaría fuera de 1..{@value Cart#MAX_LINE_QUANTITY}. */
	public static final class LineQuantityExceeded extends CartRuleViolation {

		private static final long serialVersionUID = 1L;

		LineQuantityExceeded() {
			super("la cantidad de la línea debe estar entre 1 y " + Cart.MAX_LINE_QUANTITY);
		}

	}

	/** El producto no tiene unidades disponibles. */
	public static final class OutOfStock extends CartRuleViolation {

		private static final long serialVersionUID = 1L;

		OutOfStock() {
			super("el producto está agotado");
		}

	}

	/** La cantidad pedida supera las unidades disponibles. */
	public static final class InsufficientStock extends CartRuleViolation {

		private static final long serialVersionUID = 1L;

		InsufficientStock() {
			super("no hay stock suficiente para la cantidad pedida");
		}

	}

	/** El carrito ya tiene {@value Cart#MAX_LINES} productos distintos. */
	public static final class CartFull extends CartRuleViolation {

		private static final long serialVersionUID = 1L;

		CartFull() {
			super("el carrito alcanzó el máximo de productos distintos");
		}

	}

	/** El carrito no tiene una línea del producto. */
	public static final class LineNotFound extends CartRuleViolation {

		private static final long serialVersionUID = 1L;

		LineNotFound() {
			super("el carrito no contiene el producto");
		}

	}

}

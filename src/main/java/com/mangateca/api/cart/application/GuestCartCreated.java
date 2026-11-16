package com.mangateca.api.cart.application;

/**
 * Carrito de invitado recién creado. La credencial en claro solo existe aquí: no se guarda ni se vuelve a devolver.
 *
 * @param guestCartToken credencial opaca para la cabecera {@code Guest-Cart-Token}
 * @param cart carrito calculado, con la primera línea si se pidió
 */
public record GuestCartCreated(String guestCartToken, CartSummary cart) {

	/** Nunca expone la credencial en claro. */
	@Override
	public String toString() {
		return "GuestCartCreated[cart=" + this.cart + "]";
	}

}

package com.mangateca.api.wishlist.domain;

/** La lista de deseos del cliente ya tiene el máximo de productos (FR-004); la aplicación la traduce a 409. */
public class WishlistFullException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public WishlistFullException() {
		super("La lista de deseos está llena (máximo " + WishlistItem.MAX_ITEMS + " productos).");
	}

}

package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

import com.mangateca.api.catalog.Money;

/**
 * Ventana de una oferta, inmutable y sin identidad: es lo que guardan las entradas cacheadas, para que el precio se
 * resuelva con el reloj al servir y no al cargar (R5, SC-006). Periodo semiabierto {@code [startsAt, endsAt)}.
 */
public record OfferWindow(long salePrice, long previousPrice, Instant startsAt, Instant endsAt) {

	public boolean isActiveAt(Instant at) {
		return !at.isBefore(this.startsAt) && at.isBefore(this.endsAt);
	}

	/** La ventana vigente en {@code at}, si hay; las ofertas de un producto nunca se solapan. */
	public static Optional<OfferWindow> active(Collection<OfferWindow> windows, Instant at) {
		return windows.stream().filter(window -> window.isActiveAt(at)).findFirst();
	}

	/** {@code salePrice} si hay una oferta vigente en {@code at}; si no, el precio normal. */
	public static Money effectivePrice(Money price, Collection<OfferWindow> windows, Instant at) {
		return active(windows, at).map(window -> Money.clp(window.salePrice())).orElse(price);
	}

}

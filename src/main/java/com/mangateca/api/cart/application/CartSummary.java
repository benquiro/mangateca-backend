package com.mangateca.api.cart.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Carrito calculado: {@code total} y {@code totalQuantity} suman solo las líneas {@code AVAILABLE} (FR-010). */
public record CartSummary(List<CartLine> lines, BigDecimal total, int totalQuantity) {

	public static final CartSummary EMPTY = new CartSummary(List.of(), BigDecimal.ZERO, 0);

	public CartSummary {
		lines = List.copyOf(lines);
		Objects.requireNonNull(total, "total");
	}

	public static CartSummary of(List<CartLine> lines) {
		BigDecimal total = BigDecimal.ZERO;
		int totalQuantity = 0;
		for (CartLine line : lines) {
			if (line.status().countsTowardsTotal()) {
				total = total.add(Objects.requireNonNull(line.subtotal()));
				totalQuantity += line.quantity();
			}
		}
		return new CartSummary(lines, total, totalQuantity);
	}

}

package com.mangateca.api.cart.application;

import com.mangateca.api.cart.ShippingPolicy;
import com.mangateca.api.cart.ShippingQuote;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Carrito calculado: los montos y {@code totalQuantity} consideran solo las líneas {@code AVAILABLE} (FR-010, FR-002).
 */
public record CartSummary(List<CartLine> lines, BigDecimal productsSubtotal, BigDecimal shippingCost,
		BigDecimal payableTotal, BigDecimal missingForFreeShipping, int totalQuantity) {

	public CartSummary {
		lines = List.copyOf(lines);
		Objects.requireNonNull(productsSubtotal, "productsSubtotal");
		Objects.requireNonNull(shippingCost, "shippingCost");
		Objects.requireNonNull(payableTotal, "payableTotal");
		Objects.requireNonNull(missingForFreeShipping, "missingForFreeShipping");
	}

	public static CartSummary of(List<CartLine> lines, ShippingPolicy shippingPolicy) {
		BigDecimal productsSubtotal = BigDecimal.ZERO;
		int totalQuantity = 0;
		for (CartLine line : lines) {
			if (line.status().countsTowardsTotal()) {
				productsSubtotal = productsSubtotal.add(Objects.requireNonNull(line.subtotal()));
				totalQuantity += line.quantity();
			}
		}
		ShippingQuote quote = shippingPolicy.quote(productsSubtotal);
		return new CartSummary(lines, quote.productsSubtotal(), quote.shippingCost(), quote.payableTotal(),
				quote.missingForFreeShipping(), totalQuantity);
	}

}

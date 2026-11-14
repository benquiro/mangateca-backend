package com.mangateca.api.cart;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Resultado del cálculo de envío sobre un subtotal de productos en CLP (escala 0) (FR-001, FR-002, data-model §1).
 */
public record ShippingQuote(BigDecimal productsSubtotal, BigDecimal shippingCost, BigDecimal payableTotal,
		BigDecimal missingForFreeShipping) {

	public ShippingQuote {
		Objects.requireNonNull(productsSubtotal, "productsSubtotal");
		Objects.requireNonNull(shippingCost, "shippingCost");
		Objects.requireNonNull(payableTotal, "payableTotal");
		Objects.requireNonNull(missingForFreeShipping, "missingForFreeShipping");
	}

}

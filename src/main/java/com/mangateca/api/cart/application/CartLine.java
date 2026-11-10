package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.CartLineStatus;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Línea del carrito con precio vigente; {@code unitPrice} y {@code subtotal} son nulos solo con {@code UNAVAILABLE}. */
public record CartLine(UUID productId, String title, String coverUrl, @Nullable BigDecimal unitPrice, int quantity,
		@Nullable BigDecimal subtotal, CartLineStatus status) {

	public CartLine {
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(coverUrl, "coverUrl");
		Objects.requireNonNull(status, "status");
		boolean priced = unitPrice != null && subtotal != null;
		boolean unpriced = unitPrice == null && subtotal == null;
		if (status.showsPrice() ? !priced : !unpriced) {
			throw new IllegalArgumentException("unitPrice y subtotal son nulos solo con UNAVAILABLE");
		}
	}

}

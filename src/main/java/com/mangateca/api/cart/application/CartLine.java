package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.CartLineStatus;
import com.mangateca.api.catalog.ProductCredits;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Línea del carrito con precio vigente; {@code unitPrice} y {@code subtotal} son nulos solo con {@code UNAVAILABLE}. */
public record CartLine(UUID productId, String title, String coverUrl, @Nullable BigDecimal unitPrice, int quantity,
		@Nullable BigDecimal subtotal, CartLineStatus status, List<ProductCredits.Credit> authors,
		ProductCredits.@Nullable Credit publisher) {

	public CartLine(UUID productId, String title, String coverUrl, @Nullable BigDecimal unitPrice, int quantity,
			@Nullable BigDecimal subtotal, CartLineStatus status) {
		this(productId, title, coverUrl, unitPrice, quantity, subtotal, status, List.of(), null);
	}

	public CartLine {
		authors = List.copyOf(authors);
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

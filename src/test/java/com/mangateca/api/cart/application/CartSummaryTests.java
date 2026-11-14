package com.mangateca.api.cart.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.cart.ShippingPolicy;
import com.mangateca.api.cart.config.ShippingProperties;
import com.mangateca.api.cart.domain.CartLineStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class CartSummaryTests {

	private static final ShippingPolicy POLICY = new ShippingPolicy(
			new ShippingProperties(new BigDecimal("3990"), new BigDecimal("50000")));

	private static CartLine line(long price, int quantity, CartLineStatus status) {
		BigDecimal unitPrice = BigDecimal.valueOf(price);
		@Nullable BigDecimal shown = status.showsPrice() ? unitPrice : null;
		@Nullable BigDecimal subtotal = status.showsPrice() ? unitPrice.multiply(BigDecimal.valueOf(quantity)) : null;
		return new CartLine(UUID.randomUUID(), "Titulo", "https://example.com/c.jpg", shown, quantity, subtotal,
				status);
	}

	@Test
	void emptySummaryHasNoLinesAndZeroTotals() {
		CartSummary empty = CartSummary.of(List.of(), POLICY);

		assertThat(empty.lines()).isEmpty();
		assertThat(empty.productsSubtotal()).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(empty.shippingCost()).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(empty.payableTotal()).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(empty.missingForFreeShipping()).isEqualByComparingTo("50000");
		assertThat(empty.totalQuantity()).isZero();
	}

	@Test
	void sumsAvailableLines() {
		CartSummary summary = CartSummary.of(List.of(line(1050, 2, CartLineStatus.AVAILABLE),
				line(300, 3, CartLineStatus.AVAILABLE)), POLICY);

		assertThat(summary.lines()).extracting(CartLine::subtotal)
			.usingElementComparator(BigDecimal::compareTo)
			.containsExactly(BigDecimal.valueOf(2100), BigDecimal.valueOf(900));
		assertThat(summary.productsSubtotal()).isEqualByComparingTo("3000");
		assertThat(summary.shippingCost()).isEqualByComparingTo("3990");
		assertThat(summary.payableTotal()).isEqualByComparingTo("6990");
		assertThat(summary.missingForFreeShipping()).isEqualByComparingTo("47000");
		assertThat(summary.totalQuantity()).isEqualTo(5);
	}

	@Test
	void excludesNonAvailableLinesFromTotals() {
		CartSummary summary = CartSummary.of(List.of(line(500, 1, CartLineStatus.AVAILABLE),
				line(1000, 2, CartLineStatus.INSUFFICIENT_STOCK), line(1000, 2, CartLineStatus.OUT_OF_STOCK),
				line(1000, 2, CartLineStatus.UNAVAILABLE)), POLICY);

		assertThat(summary.productsSubtotal()).isEqualByComparingTo("500");
		assertThat(summary.shippingCost()).isEqualByComparingTo("3990");
		assertThat(summary.payableTotal()).isEqualByComparingTo("4490");
		assertThat(summary.missingForFreeShipping()).isEqualByComparingTo("49500");
		assertThat(summary.totalQuantity()).isEqualTo(1);
		assertThat(summary.lines().get(1).unitPrice()).isEqualByComparingTo("1000");
		assertThat(summary.lines().get(1).subtotal()).isEqualByComparingTo("2000");
		assertThat(summary.lines().get(2).subtotal()).isEqualByComparingTo("2000");
		assertThat(summary.lines().get(3).unitPrice()).isNull();
		assertThat(summary.lines().get(3).subtotal()).isNull();
	}

	@Test
	void sumsLargeAmountsWithoutPrecisionLoss() {
		List<CartLine> lines = IntStream.range(0, 50).mapToObj(i -> line(9_999_999, 10, CartLineStatus.AVAILABLE))
			.toList();

		CartSummary summary = CartSummary.of(lines, POLICY);

		assertThat(summary.productsSubtotal()).isEqualByComparingTo("4999999500");
		assertThat(summary.shippingCost()).isEqualByComparingTo("0");
		assertThat(summary.payableTotal()).isEqualByComparingTo("4999999500");
		assertThat(summary.missingForFreeShipping()).isEqualByComparingTo("0");
		assertThat(summary.totalQuantity()).isEqualTo(500);
	}

}

package com.mangateca.api.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.mangateca.api.cart.config.ShippingProperties;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** FR-001, FR-002, data-model §1: cálculo de envío plano y umbral de envío gratis. */
class ShippingPolicyTests {

	private final ShippingPolicy policy = new ShippingPolicy(
			new ShippingProperties(new BigDecimal("3990"), new BigDecimal("50000")));

	@Test
	@DisplayName("Subtotal 0 devuelve envío 0, total 0 y falta igual al umbral")
	void quotesZeroSubtotal() {
		ShippingQuote quote = policy.quote(BigDecimal.ZERO);

		assertScaleZero(quote);
		assertThat(quote.productsSubtotal()).isEqualByComparingTo("0");
		assertThat(quote.shippingCost()).isEqualByComparingTo("0");
		assertThat(quote.payableTotal()).isEqualByComparingTo("0");
		assertThat(quote.missingForFreeShipping()).isEqualByComparingTo("50000");
	}

	@Test
	@DisplayName("Subtotal bajo el umbral (49.999) cobra tarifa plana y falta 1")
	void quotesBelowThreshold() {
		ShippingQuote quote = policy.quote(new BigDecimal("49999"));

		assertScaleZero(quote);
		assertThat(quote.productsSubtotal()).isEqualByComparingTo("49999");
		assertThat(quote.shippingCost()).isEqualByComparingTo("3990");
		assertThat(quote.payableTotal()).isEqualByComparingTo("53989");
		assertThat(quote.missingForFreeShipping()).isEqualByComparingTo("1");
	}

	@Test
	@DisplayName("Subtotal igual o mayor al umbral (50.000 y 80.000) da envío 0 y falta 0")
	void quotesAtOrAboveThreshold() {
		ShippingQuote exact = policy.quote(new BigDecimal("50000"));
		assertScaleZero(exact);
		assertThat(exact.shippingCost()).isEqualByComparingTo("0");
		assertThat(exact.payableTotal()).isEqualByComparingTo("50000");
		assertThat(exact.missingForFreeShipping()).isEqualByComparingTo("0");

		ShippingQuote above = policy.quote(new BigDecimal("80000"));
		assertScaleZero(above);
		assertThat(above.shippingCost()).isEqualByComparingTo("0");
		assertThat(above.payableTotal()).isEqualByComparingTo("80000");
		assertThat(above.missingForFreeShipping()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("Tarifa 0 da envío 0 con cualquier subtotal")
	void quotesFreeFlatRate() {
		ShippingPolicy freePolicy = new ShippingPolicy(
				new ShippingProperties(BigDecimal.ZERO, new BigDecimal("50000")));

		ShippingQuote quote = freePolicy.quote(new BigDecimal("10000"));
		assertScaleZero(quote);
		assertThat(quote.shippingCost()).isEqualByComparingTo("0");
		assertThat(quote.payableTotal()).isEqualByComparingTo("10000");
		assertThat(quote.missingForFreeShipping()).isEqualByComparingTo("40000");
	}

	@Test
	@DisplayName("Subtotal negativo lanza IllegalArgumentException")
	void rejectsNegativeSubtotal() {
		assertThatIllegalArgumentException().isThrownBy(() -> policy.quote(new BigDecimal("-1")));
	}

	private static void assertScaleZero(ShippingQuote quote) {
		assertThat(quote.productsSubtotal().scale()).isZero();
		assertThat(quote.shippingCost().scale()).isZero();
		assertThat(quote.payableTotal().scale()).isZero();
		assertThat(quote.missingForFreeShipping().scale()).isZero();
	}

}

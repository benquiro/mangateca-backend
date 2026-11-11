package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrderLineTests {

	private static final UUID PRODUCT = UUID.randomUUID();

	@Test
	@DisplayName("FR-003: el subtotal es precio unitario por cantidad, en CLP sin decimales")
	void shouldComputeSubtotal() {
		OrderLine line = OrderLine.of(PRODUCT, "Título", BigDecimal.valueOf(1050), 2);

		assertThat(line.getSubtotal()).isEqualTo(BigDecimal.valueOf(2100));
		assertThat(line.getSubtotal().scale()).isZero();
		assertThat(line.getProductId()).isEqualTo(PRODUCT);
		assertThat(line.getTitle()).isEqualTo("Título");
		assertThat(line.getQuantity()).isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 11 })
	@DisplayName("data-model §2: cantidad fuera de 1..10 se rechaza")
	void shouldRejectQuantityOutOfRange(int quantity) {
		assertThatThrownBy(() -> OrderLine.of(PRODUCT, "Título", BigDecimal.valueOf(1050), quantity))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(longs = { 0, -1 })
	@DisplayName("data-model §2: precio unitario no positivo se rechaza")
	void shouldRejectNonPositiveUnitPrice(long price) {
		assertThatThrownBy(() -> OrderLine.of(PRODUCT, "Título", BigDecimal.valueOf(price), 1))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("data-model §2: título en blanco o de más de 300 caracteres se rechaza")
	void shouldRejectInvalidTitle() {
		assertThatThrownBy(() -> OrderLine.of(PRODUCT, "  ", BigDecimal.ONE, 1))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> OrderLine.of(PRODUCT, "a".repeat(301), BigDecimal.ONE, 1))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("R10: 10 × 9 999 999 no pierde precisión")
	void shouldKeepPrecisionForLargeAmounts() {
		OrderLine line = OrderLine.of(PRODUCT, "Título", BigDecimal.valueOf(9_999_999), 10);

		assertThat(line.getSubtotal()).isEqualTo(BigDecimal.valueOf(99_999_990));
	}

}

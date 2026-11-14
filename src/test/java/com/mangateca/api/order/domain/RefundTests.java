package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RefundTests {

	private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");

	private Order order;

	private PaymentAttempt approved;

	@BeforeEach
	void setUp() {
		order = Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com",
				new ShippingAddress("Ana", "Calle 1", null, "Providencia", "Metropolitana", "+56911111111"),
				List.of(OrderLine.of(UUID.randomUUID(), "Uno", BigDecimal.valueOf(1000), 3)), BigDecimal.ZERO, NOW);
		approved = PaymentAttempt.pending(BigDecimal.valueOf(3000), "pay-1", "gk-1", NOW);
		order.startPayment(approved);
		order.approvePayment("pay-1", NOW);
	}

	@Test
	@DisplayName("data-model §3: reembolso por el total con referencia de 1 a 64 caracteres")
	void shouldCreateRefund() {
		Refund refund = Refund.of(order, approved, BigDecimal.valueOf(3000), "r".repeat(64),
				RefundReason.ADMIN_CANCELLATION, NOW);

		assertThat(refund.getId()).isNotNull();
		assertThat(refund.getAmount()).isEqualTo(BigDecimal.valueOf(3000));
		assertThat(refund.getPaymentAttempt()).isSameAs(approved);
		assertThat(refund.getGatewayReference()).hasSize(64);
		assertThat(refund.getReason()).isEqualTo(RefundReason.ADMIN_CANCELLATION);
		assertThat(refund.getRefundedAt()).isEqualTo(NOW);
		assertThat(Refund.of(order, approved, BigDecimal.valueOf(3000), "r", RefundReason.LATE_APPROVAL, NOW)
			.getGatewayReference()).isEqualTo("r");
	}

	@Test
	@DisplayName("FR-005: monto no positivo o distinto del total se rechaza")
	void shouldRejectInvalidAmount() {
		assertThatThrownBy(
				() -> Refund.of(order, approved, BigDecimal.ZERO, "ref", RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(
				() -> Refund.of(order, approved, BigDecimal.valueOf(2999), "ref", RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("data-model §3: referencia en blanco o de más de 64 caracteres se rechaza")
	void shouldRejectInvalidReference() {
		assertThatThrownBy(
				() -> Refund.of(order, approved, BigDecimal.valueOf(3000), " ", RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Refund.of(order, approved, BigDecimal.valueOf(3000), "r".repeat(65),
				RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("data-model §3: todos los campos son obligatorios")
	void shouldRequireAllFields() {
		BigDecimal total = BigDecimal.valueOf(3000);
		assertThatThrownBy(() -> Refund.of(null, approved, total, "ref", RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Refund.of(order, null, total, "ref", RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Refund.of(order, approved, null, "ref", RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Refund.of(order, approved, total, null, RefundReason.ADMIN_CANCELLATION, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Refund.of(order, approved, total, "ref", null, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Refund.of(order, approved, total, "ref", RefundReason.ADMIN_CANCELLATION, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

}

package com.mangateca.api.order.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;

/**
 * Reembolso inmutable del pago aprobado de una orden cancelada por un administrador o por aprobación tardía
 * (data-model §3). Siempre por el total: sin reembolsos parciales. Solo lo crean {@link Order#cancelByAdmin} y
 * {@link Order#approveLatePayment}.
 */
@Entity
@Table(name = "refunds")
@Getter
public class Refund {

	public static final int MAX_REFERENCE_LENGTH = 64;

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	@Getter(AccessLevel.NONE)
	private Order order;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "payment_attempt_id", nullable = false)
	private PaymentAttempt paymentAttempt;

	@Convert(converter = AbstractMoneyConverter.Positive.class)
	@Column(nullable = false, precision = 12, scale = 0)
	private Money amount;

	@Column(name = "gateway_reference", nullable = false, length = MAX_REFERENCE_LENGTH)
	private String gatewayReference;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private RefundReason reason;

	@Column(name = "refunded_at", nullable = false)
	private Instant refundedAt;

	protected Refund() {
		// JPA
	}

	private Refund(Order order, PaymentAttempt paymentAttempt, Money amount, String gatewayReference,
			RefundReason reason, Instant refundedAt) {
		this.id = UUID.randomUUID();
		this.order = order;
		this.paymentAttempt = paymentAttempt;
		this.amount = amount;
		this.gatewayReference = gatewayReference;
		this.reason = reason;
		this.refundedAt = refundedAt;
	}

	/**
	 * Reembolso del intento {@code paymentAttempt} de {@code order}. Campo ausente, monto no positivo o distinto del
	 * total, o referencia en blanco o de más de {@value #MAX_REFERENCE_LENGTH} caracteres →
	 * {@link IllegalArgumentException}.
	 */
	static Refund of(Order order, PaymentAttempt paymentAttempt, Money amount, String gatewayReference,
			RefundReason reason, Instant refundedAt) {
		if (order == null || paymentAttempt == null || amount == null || gatewayReference == null || reason == null
				|| refundedAt == null) {
			throw new IllegalArgumentException("todos los campos del reembolso son obligatorios");
		}
		if (!amount.isPositive() || !amount.equals(order.getTotal())) {
			throw new IllegalArgumentException("el reembolso debe ser por el total de la orden");
		}
		if (gatewayReference.isBlank() || gatewayReference.length() > MAX_REFERENCE_LENGTH) {
			throw new IllegalArgumentException(
					"la referencia del reembolso es obligatoria y tiene un máximo de 64 caracteres");
		}
		return new Refund(order, paymentAttempt, amount, gatewayReference, reason, refundedAt);
	}

}

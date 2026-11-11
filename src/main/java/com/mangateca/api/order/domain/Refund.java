package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;

/**
 * Reembolso inmutable del pago aprobado de una orden cancelada por un administrador (data-model §3). Siempre por el
 * total: sin reembolsos parciales. Solo lo crea {@link Order#cancelByAdmin}.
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

	@Column(nullable = false, precision = 12, scale = 0)
	private BigDecimal amount;

	@Column(name = "gateway_reference", nullable = false, length = MAX_REFERENCE_LENGTH)
	private String gatewayReference;

	@Column(name = "refunded_at", nullable = false)
	private Instant refundedAt;

	protected Refund() {
		// JPA
	}

	private Refund(Order order, PaymentAttempt paymentAttempt, BigDecimal amount, String gatewayReference,
			Instant refundedAt) {
		this.id = UUID.randomUUID();
		this.order = order;
		this.paymentAttempt = paymentAttempt;
		this.amount = amount;
		this.gatewayReference = gatewayReference;
		this.refundedAt = refundedAt;
	}

	/**
	 * Reembolso del intento {@code paymentAttempt} de {@code order}. Campo ausente, monto no positivo o distinto del
	 * total, o referencia en blanco o de más de {@value #MAX_REFERENCE_LENGTH} caracteres →
	 * {@link IllegalArgumentException}.
	 */
	static Refund of(Order order, PaymentAttempt paymentAttempt, BigDecimal amount, String gatewayReference,
			Instant refundedAt) {
		if (order == null || paymentAttempt == null || amount == null || gatewayReference == null
				|| refundedAt == null) {
			throw new IllegalArgumentException("todos los campos del reembolso son obligatorios");
		}
		if (amount.signum() <= 0 || amount.compareTo(order.getTotal()) != 0) {
			throw new IllegalArgumentException("el reembolso debe ser por el total de la orden");
		}
		if (gatewayReference.isBlank() || gatewayReference.length() > MAX_REFERENCE_LENGTH) {
			throw new IllegalArgumentException("la referencia del reembolso es obligatoria y tiene un máximo de 64 caracteres");
		}
		return new Refund(order, paymentAttempt, amount, gatewayReference, refundedAt);
	}

}

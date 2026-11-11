package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;

/** Intento de pago inmutable. Sin datos del medio de pago: el token nunca se guarda (FR-010). */
@Entity
@Table(name = "payment_attempts")
@Getter
public class PaymentAttempt {

	public static final int MAX_REFERENCE_LENGTH = 64;

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	@Getter(AccessLevel.NONE)
	private Order order;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private PaymentAttemptResult result;

	@Column(nullable = false, precision = 12, scale = 0)
	private BigDecimal amount;

	@Column(name = "gateway_reference", nullable = false, length = MAX_REFERENCE_LENGTH)
	private String gatewayReference;

	@Column(name = "attempted_at", nullable = false)
	private Instant attemptedAt;

	protected PaymentAttempt() {
		// JPA
	}

	private PaymentAttempt(PaymentAttemptResult result, BigDecimal amount, String gatewayReference,
			Instant attemptedAt) {
		this.id = UUID.randomUUID();
		this.result = result;
		this.amount = amount;
		this.gatewayReference = gatewayReference;
		this.attemptedAt = attemptedAt;
	}

	/**
	 * Intento sin orden asignada ({@link Order#recordPayment} lo asocia). Monto no positivo o referencia en blanco o de
	 * más de {@value #MAX_REFERENCE_LENGTH} caracteres → {@link IllegalArgumentException}.
	 */
	public static PaymentAttempt of(PaymentAttemptResult result, BigDecimal amount, String reference, Instant at) {
		if (amount.signum() <= 0) {
			throw new IllegalArgumentException("el monto del intento debe ser positivo");
		}
		if (reference.isBlank() || reference.length() > MAX_REFERENCE_LENGTH) {
			throw new IllegalArgumentException("la referencia de la pasarela es obligatoria y tiene un máximo de 64 caracteres");
		}
		return new PaymentAttempt(result, amount, reference, at);
	}

	void attach(Order order) {
		this.order = order;
	}

}

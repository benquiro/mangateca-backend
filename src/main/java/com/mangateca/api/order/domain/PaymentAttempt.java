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
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * Intento de pago de una orden (data-model §1). Puede nacer como {@code REQUESTED} mientras la pasarela responde fuera
 * de bloqueo en BD y pasar a {@code PENDING}, o bien directo {@code PENDING}; termina una sola vez en {@code APPROVED}
 * o {@code DECLINED} vía {@link Order}. Sin datos del medio de pago: el token nunca se guarda (FR-017).
 */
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

	@Convert(converter = AbstractMoneyConverter.Positive.class)
	@Column(nullable = false, precision = 12, scale = 0)
	private Money amount;

	@Column(name = "gateway_reference", length = MAX_REFERENCE_LENGTH)
	private @Nullable String gatewayReference;

	@Column(name = "gateway_idempotency_key", length = MAX_REFERENCE_LENGTH)
	private @Nullable String gatewayIdempotencyKey;

	@Column(name = "attempted_at", nullable = false)
	private Instant attemptedAt;

	@Column(name = "resolved_at")
	private @Nullable Instant resolvedAt;

	protected PaymentAttempt() {
		// JPA
	}

	private PaymentAttempt(PaymentAttemptResult result, Money amount, @Nullable String gatewayReference,
			String gatewayIdempotencyKey, Instant attemptedAt) {
		this.id = UUID.randomUUID();
		this.result = result;
		this.amount = amount;
		this.gatewayReference = gatewayReference;
		this.gatewayIdempotencyKey = gatewayIdempotencyKey;
		this.attemptedAt = attemptedAt;
		this.resolvedAt = null;
	}

	/**
	 * Reserva previa {@code REQUESTED} sin referencia externa mientras corre el cobro HTTP fuera del bloqueo en BD (H09).
	 */
	public static PaymentAttempt requested(Money amount, String gatewayIdempotencyKey, Instant at) {
		validateBase(amount, gatewayIdempotencyKey, at);
		return new PaymentAttempt(PaymentAttemptResult.REQUESTED, amount, null, gatewayIdempotencyKey, at);
	}

	/**
	 * Intento inicial {@code PENDING} sin orden asignada ({@link Order#startPayment} lo asocia). Monto no positivo o
	 * referencia/clave en blanco o de más de {@value #MAX_REFERENCE_LENGTH} caracteres → {@link IllegalArgumentException}.
	 */
	public static PaymentAttempt pending(Money amount, String reference, String gatewayIdempotencyKey,
			Instant at) {
		validateBase(amount, gatewayIdempotencyKey, at);
		validateReference(reference);
		return new PaymentAttempt(PaymentAttemptResult.PENDING, amount, reference, gatewayIdempotencyKey, at);
	}

	private static void validateBase(Money amount, String gatewayIdempotencyKey, Instant at) {
		if (amount == null || !amount.isPositive()) {
			throw new IllegalArgumentException("el monto del intento debe ser positivo");
		}
		if (gatewayIdempotencyKey == null || gatewayIdempotencyKey.isBlank()
				|| gatewayIdempotencyKey.length() > MAX_REFERENCE_LENGTH) {
			throw new IllegalArgumentException(
					"la clave de cobro es obligatoria y tiene un máximo de 64 caracteres");
		}
		if (at == null) {
			throw new IllegalArgumentException("el instante del intento es obligatorio");
		}
	}

	private static void validateReference(String reference) {
		if (reference == null || reference.isBlank() || reference.length() > MAX_REFERENCE_LENGTH) {
			throw new IllegalArgumentException(
					"la referencia de la pasarela es obligatoria y tiene un máximo de 64 caracteres");
		}
	}

	void attach(Order order) {
		this.order = order;
	}

	void markPending(String reference) {
		if (this.result != PaymentAttemptResult.REQUESTED) {
			throw new PaymentAttemptTransitionException();
		}
		validateReference(reference);
		this.result = PaymentAttemptResult.PENDING;
		this.gatewayReference = reference;
	}

	void approve(Instant now) {
		resolve(PaymentAttemptResult.APPROVED, now);
	}

	void decline(Instant now) {
		resolve(PaymentAttemptResult.DECLINED, now);
	}

	private void resolve(PaymentAttemptResult target, Instant now) {
		if (this.result != PaymentAttemptResult.PENDING) {
			throw new PaymentAttemptTransitionException();
		}
		if (now == null) {
			throw new IllegalArgumentException("el instante de resolución es obligatorio");
		}
		this.result = target;
		this.resolvedAt = now;
	}

}

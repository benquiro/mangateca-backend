package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Registro de auditoría de cada notificación con firma válida procesada por la API (FR-028, R6).
 */
@Entity
@Table(name = "payment_notifications")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentNotification implements Persistable<UUID> {

	public static final int MAX_ID_LENGTH = 64;

	@Id
	private UUID id;

	@Column(name = "request_id", nullable = false, length = MAX_ID_LENGTH)
	private String requestId;

	@Column(name = "gateway_payment_id", nullable = false, length = MAX_ID_LENGTH)
	private String gatewayPaymentId;

	@Column(name = "payment_attempt_id")
	private @Nullable UUID paymentAttemptId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private NotificationOutcome outcome;

	@Column(name = "received_at", nullable = false)
	private Instant receivedAt;

	@Transient
	@Getter(AccessLevel.NONE)
	private boolean isNew;

	private PaymentNotification(String requestId, String gatewayPaymentId, @Nullable UUID paymentAttemptId,
			NotificationOutcome outcome, Instant receivedAt) {
		this.id = UUID.randomUUID();
		this.requestId = requireIdentifier(requestId, "requestId");
		this.gatewayPaymentId = requireIdentifier(gatewayPaymentId, "gatewayPaymentId");
		this.paymentAttemptId = paymentAttemptId;
		this.outcome = Objects.requireNonNull(outcome, "outcome");
		this.receivedAt = Objects.requireNonNull(receivedAt, "receivedAt");
		this.isNew = true;
	}

	public static PaymentNotification applied(String requestId, String gatewayPaymentId, UUID paymentAttemptId,
			Instant receivedAt) {
		return new PaymentNotification(requestId, gatewayPaymentId,
				Objects.requireNonNull(paymentAttemptId, "paymentAttemptId"), NotificationOutcome.APPLIED, receivedAt);
	}

	public static PaymentNotification duplicate(String requestId, String gatewayPaymentId, UUID paymentAttemptId,
			Instant receivedAt) {
		return new PaymentNotification(requestId, gatewayPaymentId,
				Objects.requireNonNull(paymentAttemptId, "paymentAttemptId"), NotificationOutcome.DUPLICATE,
				receivedAt);
	}

	public static PaymentNotification unknown(String requestId, String gatewayPaymentId, Instant receivedAt) {
		return new PaymentNotification(requestId, gatewayPaymentId, null, NotificationOutcome.UNKNOWN, receivedAt);
	}

	@Override
	public boolean isNew() {
		return this.isNew;
	}

	@PostLoad
	@PostPersist
	void markNotNew() {
		this.isNew = false;
	}

	private static String requireIdentifier(String value, String name) {
		if (value == null || value.isBlank() || value.length() > MAX_ID_LENGTH) {
			throw new IllegalArgumentException(name + " es obligatorio y tiene un máximo de 64 caracteres");
		}
		return value;
	}

}

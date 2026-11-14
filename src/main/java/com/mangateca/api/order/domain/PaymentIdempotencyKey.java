package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * Registro de idempotencia cliente → API en {@code payment_idempotency_keys} (FR-011…FR-016, research R7). Solo
 * lectura JPA; las mutaciones concurrentes usan las sentencias nativas atómicas de
 * {@link PaymentIdempotencyKeyRepository}.
 */
@Entity
@Table(name = "payment_idempotency_keys")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentIdempotencyKey {

	@EmbeddedId
	private PaymentIdempotencyKeyId id;

	@Column(nullable = false)
	private byte[] fingerprint;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 12)
	private PaymentIdempotencyStatus status;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "response_status")
	private @Nullable Integer responseStatus;

	@Column(name = "response_body", columnDefinition = "text")
	private @Nullable String responseBody;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "locked_at", nullable = false)
	private Instant lockedAt;

}

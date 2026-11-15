package com.mangateca.api.order.application.idempotency;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.PaymentIdempotencyKey;
import com.mangateca.api.order.domain.PaymentIdempotencyKeyId;
import com.mangateca.api.order.domain.PaymentIdempotencyKeyRepository;
import com.mangateca.api.order.domain.PaymentIdempotencyStatus;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gestiona la idempotencia cliente → API en transacciones cortas independientes del cobro (FR-011…FR-016, research
 * R7). Nunca retiene un bloqueo durante la llamada a la pasarela.
 */
@Service
public class PaymentIdempotency {

	private static final int MAX_RACE_RETRIES = 3;

	private final PaymentIdempotencyKeyRepository repository;

	private final Duration inProgressTimeout;

	private final TransactionTemplate requiresNew;

	private final Clock clock;

	public PaymentIdempotency(PaymentIdempotencyKeyRepository repository, PaymentProperties properties,
			PlatformTransactionManager transactionManager, Clock clock) {
		this.repository = repository;
		this.inProgressTimeout = properties.idempotency().inProgressTimeout();
		this.requiresNew = new TransactionTemplate(transactionManager);
		this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.clock = clock;
	}

	/**
	 * Reserva la clave para ejecutar la operación o devuelve si debe reproducirse, rechazarse por uso distinto o
	 * esperar por otra ejecución en curso.
	 */
	public IdempotencyStart begin(UUID customerId, String idempotencyKey, byte[] fingerprint) {
		return Objects.requireNonNull(this.requiresNew.execute(status -> {
			PaymentIdempotencyKeyId pk = new PaymentIdempotencyKeyId(customerId, idempotencyKey);
			for (int attempt = 0; attempt < MAX_RACE_RETRIES; attempt++) {
				Instant now = this.clock.instant();
				if (this.repository.insertInProgress(customerId, idempotencyKey, fingerprint, now) == 1) {
					return new IdempotencyStart.Proceed();
				}
				Optional<PaymentIdempotencyKey> existing = this.repository.findById(pk);
				if (existing.isEmpty()) {
					// Otra petición liberó la clave entre insertInProgress y findById; se reintenta adquirirla.
					continue;
				}
				PaymentIdempotencyKey row = existing.get();
				if (!MessageDigest.isEqual(row.getFingerprint(), fingerprint)) {
					return new IdempotencyStart.Mismatch();
				}
				if (row.getStatus() == PaymentIdempotencyStatus.COMPLETED) {
					return new IdempotencyStart.Replay(Objects.requireNonNull(row.getResponseStatus()),
							Objects.requireNonNull(row.getResponseBody()));
				}
				Duration lockedFor = Duration.between(row.getLockedAt(), now);
				if (lockedFor.compareTo(this.inProgressTimeout) > 0) {
					int taken = this.repository.takeOverExpired(customerId, idempotencyKey, row.getLockedAt(), now);
					if (taken == 1) {
						return new IdempotencyStart.Proceed(true);
					}
				}
				return new IdempotencyStart.InProgress();
			}
			return new IdempotencyStart.InProgress();
		}));
	}

	/** Fija una respuesta definitiva (202, 404 o 409 de estado) para reproducirla en reenvíos futuros. */
	public void complete(UUID customerId, String idempotencyKey, int status, String body) {
		this.requiresNew.executeWithoutResult(tx -> this.repository.complete(customerId, idempotencyKey, status, body));
	}

	/** Libera la clave tras un resultado no definitivo (503, 409 payment-in-progress, fallo inesperado). */
	public void release(UUID customerId, String idempotencyKey) {
		this.requiresNew.executeWithoutResult(tx -> this.repository.deleteByKey(customerId, idempotencyKey));
	}

}

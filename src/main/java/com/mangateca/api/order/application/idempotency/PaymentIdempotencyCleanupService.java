package com.mangateca.api.order.application.idempotency;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.PaymentIdempotencyKeyRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Elimina las claves de idempotencia cuya retención expiró (FR-016). Sin {@code @PreAuthorize}: lo invoca la tarea
 * programada.
 */
@Service
public class PaymentIdempotencyCleanupService {

	private final PaymentIdempotencyKeyRepository repository;

	private final Duration retention;

	private final Clock clock;

	public PaymentIdempotencyCleanupService(PaymentIdempotencyKeyRepository repository, PaymentProperties properties,
			Clock clock) {
		this.repository = repository;
		this.retention = properties.idempotency().retention();
		this.clock = clock;
	}

	@Transactional
	public int purgeExpired() {
		Instant cutoff = this.clock.instant().minus(this.retention);
		return this.repository.deleteCreatedBefore(cutoff);
	}

}

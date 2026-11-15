package com.mangateca.api.order.application.idempotency;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.PaymentIdempotencyKeyRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Elimina en lotes de 1000 las claves de idempotencia cuya retención expiró (FR-016, H24). Sin {@code @PreAuthorize}:
 * lo invoca la tarea programada.
 */
@Service
public class PaymentIdempotencyCleanupService {

	private static final int BATCH_SIZE = 1000;

	private final PaymentIdempotencyKeyRepository repository;

	private final Duration retention;

	private final Clock clock;

	private final TransactionTemplate transaction;

	public PaymentIdempotencyCleanupService(PaymentIdempotencyKeyRepository repository, PaymentProperties properties,
			Clock clock, PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.retention = properties.idempotency().retention();
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	public int purgeExpired() {
		Instant cutoff = this.clock.instant().minus(this.retention);
		int totalDeleted = 0;
		int batchDeleted;
		do {
			Integer deleted = this.transaction.execute(status -> this.repository.deleteCreatedBeforeBatch(cutoff, BATCH_SIZE));
			batchDeleted = deleted != null ? deleted : 0;
			totalDeleted += batchDeleted;
		}
		while (batchDeleted == BATCH_SIZE);
		return totalDeleted;
	}

}

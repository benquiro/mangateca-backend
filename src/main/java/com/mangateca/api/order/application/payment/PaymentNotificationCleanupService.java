package com.mangateca.api.order.application.payment;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.PaymentNotificationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Elimina en lotes de 1000 las notificaciones de webhook cuya retención expiró (H28). Sin {@code @PreAuthorize}: lo
 * invoca la tarea programada.
 */
@Service
public class PaymentNotificationCleanupService {

	private static final int BATCH_SIZE = 1000;

	private final PaymentNotificationRepository repository;

	private final Duration retention;

	private final Clock clock;

	private final TransactionTemplate transaction;

	public PaymentNotificationCleanupService(PaymentNotificationRepository repository, PaymentProperties properties,
			Clock clock, PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.retention = properties.notifications().retention();
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	public int purgeExpired() {
		Instant cutoff = this.clock.instant().minus(this.retention);
		int totalDeleted = 0;
		int batchDeleted;
		do {
			Integer deleted = this.transaction.execute(status -> this.repository.deleteReceivedBeforeBatch(cutoff, BATCH_SIZE));
			batchDeleted = deleted != null ? deleted : 0;
			totalDeleted += batchDeleted;
		}
		while (batchDeleted == BATCH_SIZE);
		return totalDeleted;
	}

}

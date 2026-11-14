package com.mangateca.api.order.config;

import com.mangateca.api.order.application.PaymentIdempotencyCleanupService;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Purga diaria de claves de idempotencia cuya retención expiró (FR-016). Sin {@code @Component}: solo existe si
 * {@link OrderSchedulingConfiguration} la registra.
 */
public class PaymentIdempotencyCleanupJob {

	private final PaymentIdempotencyCleanupService service;

	public PaymentIdempotencyCleanupJob(PaymentIdempotencyCleanupService service) {
		this.service = service;
	}

	@Scheduled(cron = "${mangateca.payments.idempotency.cleanup-cron:0 30 3 * * *}")
	public void purgeExpired() {
		this.service.purgeExpired();
	}

}

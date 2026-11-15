package com.mangateca.api.order.scheduling;

import com.mangateca.api.order.application.payment.PaymentNotificationCleanupService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Purga diaria de notificaciones de webhook cuya retención expiró (H28). Sin {@code @Component}: solo existe si
 * {@link OrderSchedulingConfiguration} la registra.
 */
public class PaymentNotificationCleanupJob {

	private final PaymentNotificationCleanupService service;

	public PaymentNotificationCleanupJob(PaymentNotificationCleanupService service) {
		this.service = service;
	}

	@Scheduled(cron = "${mangateca.payments.notifications.cleanup-cron:0 45 3 * * *}")
	@SchedulerLock(name = "payment-notification-cleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
	public void purgeExpired() {
		this.service.purgeExpired();
	}

}

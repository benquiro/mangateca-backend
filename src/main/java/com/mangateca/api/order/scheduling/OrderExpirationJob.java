package com.mangateca.api.order.scheduling;

import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Expira cada 30 s las órdenes impagas vencidas (FR-014, SC-003: a más tardar 1 minuto tras el plazo). Sin
 * {@code @Component}: solo existe si {@link OrderSchedulingConfiguration} la registra.
 */
public class OrderExpirationJob {

	private final OrderExpirationService service;

	public OrderExpirationJob(OrderExpirationService service) {
		this.service = service;
	}

	@Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT30S")
	@SchedulerLock(name = "order-expiration", lockAtMostFor = "PT5M", lockAtLeastFor = "PT25S")
	public void expireDue() {
		service.expireDue();
	}

}

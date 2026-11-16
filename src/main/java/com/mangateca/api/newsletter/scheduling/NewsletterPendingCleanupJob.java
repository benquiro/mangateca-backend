package com.mangateca.api.newsletter.scheduling;

import java.util.UUID;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;

import com.mangateca.api.newsletter.application.NewsletterService;

/**
 * Limpieza diaria de las suscripciones {@code PENDING} cuya credencial venció hace más de 7 días (FR-028a). Sin
 * {@code @Component}: solo se registra cuando {@link NewsletterSchedulingConfiguration} habilita la programación.
 */
public class NewsletterPendingCleanupJob {

	private static final Logger log = LoggerFactory.getLogger(NewsletterPendingCleanupJob.class);

	private static final String REQUEST_ID_KEY = "requestId";

	private final NewsletterService service;

	public NewsletterPendingCleanupJob(NewsletterService service) {
		this.service = service;
	}

	@Scheduled(cron = "${mangateca.newsletter.cleanup.cron:0 15 4 * * *}")
	@SchedulerLock(name = "newsletter-pending-cleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
	public void run() {
		String previous = MDC.get(REQUEST_ID_KEY);
		boolean added = previous == null || previous.isBlank();
		if (added) {
			MDC.put(REQUEST_ID_KEY, UUID.randomUUID().toString());
		}
		try {
			int deleted = this.service.purgeExpiredPending();
			log.atInfo().addKeyValue("deleted", deleted).log("Limpieza de suscripciones pendientes del boletín");
		}
		finally {
			if (added) {
				if (previous == null) {
					MDC.remove(REQUEST_ID_KEY);
				}
				else {
					MDC.put(REQUEST_ID_KEY, previous);
				}
			}
		}
	}

}

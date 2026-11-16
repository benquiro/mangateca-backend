package com.mangateca.api.contact.scheduling;

import java.util.UUID;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;

import com.mangateca.api.contact.application.ContactMessageService;

/**
 * Limpieza diaria de los mensajes de contacto con más de 24 meses (FR-028a). Sin {@code @Component}: solo se registra
 * cuando {@link ContactSchedulingConfiguration} habilita la programación. No registra datos del mensaje, solo el
 * recuento de borrados.
 */
public class ContactMessageRetentionJob {

	private static final Logger log = LoggerFactory.getLogger(ContactMessageRetentionJob.class);

	private static final String REQUEST_ID_KEY = "requestId";

	private final ContactMessageService service;

	public ContactMessageRetentionJob(ContactMessageService service) {
		this.service = service;
	}

	@Scheduled(cron = "${mangateca.contact.retention.cron:0 30 4 * * *}")
	@SchedulerLock(name = "contact-message-retention", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
	public void run() {
		String previous = MDC.get(REQUEST_ID_KEY);
		boolean added = previous == null || previous.isBlank();
		if (added) {
			MDC.put(REQUEST_ID_KEY, UUID.randomUUID().toString());
		}
		try {
			int deleted = this.service.purgeExpired();
			log.atInfo().addKeyValue("deleted", deleted).log("Limpieza de mensajes de contacto vencidos");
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

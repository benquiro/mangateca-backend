package com.mangateca.api.platform.observability;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.modulith.events.CompletedEventPublications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Borra a diario las publicaciones completadas con mas de {@code mangateca.observability.events.retention}
 * (7 dias por defecto). Nunca borra las pendientes: lo garantiza el API de Modulith.
 */
@Component
public class EventPublicationCleanupJob {

	private static final Logger log = LoggerFactory.getLogger(EventPublicationCleanupJob.class);

	private final CompletedEventPublications completed;

	private final ObservabilityProperties properties;

	EventPublicationCleanupJob(CompletedEventPublications completed, ObservabilityProperties properties) {
		this.completed = completed;
		this.properties = properties;
	}

	@Scheduled(cron = "0 15 3 * * *")
	@SchedulerLock(name = "event-publication-cleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
	public void run() {
		// El API de Modulith devuelve void: el log no puede decir cuantas filas borro (T041 pedia el numero).
		this.completed.deletePublicationsOlderThan(this.properties.events().retention());
		log.info("Limpieza de publicaciones de eventos completadas terminada (retención {})",
				this.properties.events().retention());
	}

}

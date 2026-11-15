package com.mangateca.api.platform.observability;

import java.time.Duration;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reenvia periodicamente publicaciones de eventos en estado {@code FAILED} de al menos un minuto de antiguedad sin
 * superar el maximo de intentos configurado, bajo bloqueo distribuido ShedLock (T037, FR-018, FR-020).
 */
@Component
@ConditionalOnBooleanProperty(name = "mangateca.observability.events.scheduling.enabled", matchIfMissing = true)
public class EventPublicationResubmissionJob {

	private final FailedEventPublications failedPublications;

	private final ObservabilityProperties properties;

	EventPublicationResubmissionJob(FailedEventPublications failedPublications, ObservabilityProperties properties) {
		this.failedPublications = failedPublications;
		this.properties = properties;
	}

	@Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT5M")
	@SchedulerLock(name = "event-publication-resubmission", lockAtMostFor = "PT10M", lockAtLeastFor = "PT4M")
	public void run() {
		int maxAttempts = this.properties.events().resubmission().maxAttempts();
		ResubmissionOptions options = ResubmissionOptions.defaults()
			.withMinAge(Duration.ofMinutes(1))
			.withBatchSize(100)
			.withFilter(publication -> publication.getCompletionAttempts() < maxAttempts);
		this.failedPublications.resubmit(options);
	}

}

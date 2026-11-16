package com.mangateca.api.newsletter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Propiedades {@code mangateca.newsletter.cleanup.*}: limpieza diaria de suscripciones pendientes vencidas. */
@ConfigurationProperties("mangateca.newsletter.cleanup")
public record NewsletterCleanupProperties(@DefaultValue("true") boolean enabled,
		@DefaultValue("0 15 4 * * *") String cron) {

	public NewsletterCleanupProperties {
		if (cron == null || cron.isBlank()) {
			throw new IllegalArgumentException("mangateca.newsletter.cleanup.cron no debe estar vacío");
		}
	}

}

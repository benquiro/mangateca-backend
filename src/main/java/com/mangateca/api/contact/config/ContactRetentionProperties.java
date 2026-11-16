package com.mangateca.api.contact.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Propiedades {@code mangateca.contact.retention.*}: limpieza diaria de los mensajes de más de 24 meses. */
@ConfigurationProperties("mangateca.contact.retention")
public record ContactRetentionProperties(@DefaultValue("true") boolean enabled,
		@DefaultValue("0 30 4 * * *") String cron) {

	public ContactRetentionProperties {
		if (cron == null || cron.isBlank()) {
			throw new IllegalArgumentException("mangateca.contact.retention.cron no debe estar vacío");
		}
	}

}

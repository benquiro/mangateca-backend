package com.mangateca.api.platform.observability;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Propiedades de observabilidad ({@code mangateca.observability}). La credencial del recolector de
 * metricas vive en {@code MetricsCollectorProperties}.
 */
@ConfigurationProperties("mangateca.observability")
public record ObservabilityProperties(@DefaultValue Events events) {

	/**
	 * Eventos entre modulos: retencion de publicaciones completadas, programacion y limites de reenvio.
	 */
	public record Events(@DefaultValue("P7D") Duration retention, @DefaultValue Scheduling scheduling,
			@DefaultValue Resubmission resubmission) {
	}

	/** Activa o desactiva las tareas programadas de observabilidad (los tests las desactivan). */
	public record Scheduling(@DefaultValue("true") boolean enabled) {
	}

	/** Reenvio periodico de publicaciones de eventos fallidas entre instancias. */
	public record Resubmission(@DefaultValue("5") int maxAttempts) {

		public Resubmission {
			if (maxAttempts < 1) {
				throw new IllegalArgumentException(
						"Valor invalido en mangateca.observability.events.resubmission.max-attempts: " + maxAttempts);
			}
		}

	}

}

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
	 * Eventos entre modulos: retencion de publicaciones completadas y programacion de las tareas.
	 */
	public record Events(@DefaultValue("P7D") Duration retention, @DefaultValue Scheduling scheduling) {
	}

	/** Activa o desactiva las tareas programadas de observabilidad (los tests las desactivan). */
	public record Scheduling(@DefaultValue("true") boolean enabled) {
	}

}

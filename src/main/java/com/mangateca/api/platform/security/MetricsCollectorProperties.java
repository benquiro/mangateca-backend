package com.mangateca.api.platform.security;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Credencial del recolector de metricas, valida solo para {@code /actuator/prometheus}
 * ({@code mangateca.observability.metrics}). Sin contrasena el endpoint se niega a todos. La contrasena
 * se aporta con la variable de entorno {@code MANGATECA_OBSERVABILITY_METRICS_PASSWORD} y nunca se versiona.
 */
@ConfigurationProperties("mangateca.observability.metrics")
public record MetricsCollectorProperties(@DefaultValue("metrics") String username, @Nullable String password) {

	/** Indica si hay una contrasena configurada (vacia o ausente equivale a no tener credencial). */
	public boolean hasPassword() {
		return this.password != null && !this.password.isBlank();
	}

	@Override
	public String toString() {
		return "MetricsCollectorProperties[username=" + this.username + ", password="
				+ (hasPassword() ? "***" : "<unset>") + "]";
	}

}

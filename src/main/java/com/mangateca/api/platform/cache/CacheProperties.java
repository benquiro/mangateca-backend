package com.mangateca.api.platform.cache;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuracion de la cache ({@code mangateca.cache}, FR-009). Cada modulo lee la misma propiedad con
 * {@code @Value} para registrar sus caches; este registro solo la valida al arrancar. Una caducidad menor o
 * igual que cero impide arrancar.
 */
@ConfigurationProperties("mangateca.cache")
public record CacheProperties(@DefaultValue("10m") Duration timeToLive) {

	public CacheProperties {
		if (timeToLive.isZero() || timeToLive.isNegative()) {
			throw new IllegalArgumentException("Valor invalido en la propiedad mangateca.cache.time-to-live: "
					+ timeToLive + ". Se esperaba una duracion mayor que cero.");
		}
	}

}

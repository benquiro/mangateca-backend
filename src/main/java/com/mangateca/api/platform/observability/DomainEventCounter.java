package com.mangateca.api.platform.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Cuenta los eventos de dominio publicados ({@code mangateca.events.published}, tag {@code type} con el
 * nombre simple). Solo cuentan los {@code record} del paquete de la aplicacion; los eventos del
 * framework se ignoran.
 */
@Component
class DomainEventCounter {

	private static final String BASE_PACKAGE = "com.mangateca.api.";

	private final MeterRegistry registry;

	DomainEventCounter(MeterRegistry registry) {
		this.registry = registry;
	}

	@EventListener
	void on(Object event) {
		Class<?> type = event.getClass();
		if (type.isRecord() && type.getName().startsWith(BASE_PACKAGE)) {
			Counter.builder("mangateca.events.published")
				.description("Eventos de dominio publicados, por tipo")
				.tag("type", type.getSimpleName())
				.register(this.registry)
				.increment();
		}
	}

}

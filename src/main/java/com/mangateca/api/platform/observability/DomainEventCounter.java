package com.mangateca.api.platform.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Cuenta los eventos de dominio publicados ({@code mangateca.events.published}, tag {@code type} con el
 * nombre simple). Solo cuentan los {@code record} del paquete de la aplicacion; los eventos del
 * framework se ignoran. Un evento publicado dentro de una transaccion cuenta solo si esta se confirma.
 */
@Component
class DomainEventCounter {

	private final MeterRegistry registry;

	DomainEventCounter(MeterRegistry registry) {
		this.registry = registry;
	}

	@EventListener
	void on(Object event) {
		Class<?> type = event.getClass();
		if (!type.isRecord() || !type.getName().startsWith(ApplicationPackages.BASE)) {
			return;
		}
		Counter counter = Counter.builder("mangateca.events.published")
			.description("Eventos de dominio publicados, por tipo")
			.tag("type", type.getSimpleName())
			.register(this.registry);
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			counter.increment();
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

			// afterCompletion y no afterCommit: Spring relee la lista para afterCompletion, asi que tambien
			// recibe el aviso una sincronizacion registrada durante la fase afterCommit de otra.
			@Override
			public void afterCompletion(int status) {
				if (status == STATUS_COMMITTED) {
					counter.increment();
				}
			}

		});
	}

}

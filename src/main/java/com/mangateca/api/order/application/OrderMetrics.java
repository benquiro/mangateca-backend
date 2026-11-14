package com.mangateca.api.order.application;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.PaymentAttemptResult;

/**
 * Metricas de negocio de las ordenes (feature 016). Las series se registran a 0 al arrancar y los tags salen
 * solo de enums (nunca datos personales). Una sola clase porque cuatro servicios cancelan con tres motivos.
 * Dentro de una transaccion cada contador sube solo tras el commit: una orden revertida no se cuenta.
 */
@Component
class OrderMetrics {

	/**
	 * Se llama {@code placed} y no {@code created} a proposito: el cliente de Prometheus quita el sufijo
	 * reservado {@code _created} y la serie exportada perderia su nombre.
	 */
	private final Counter placed;

	private final Map<PaymentAttemptResult, Counter> payments = new EnumMap<>(PaymentAttemptResult.class);

	private final Map<CancellationReason, Counter> cancelled = new EnumMap<>(CancellationReason.class);

	OrderMetrics(MeterRegistry registry) {
		this.placed = Counter.builder("mangateca.orders.placed")
			.description("Ordenes creadas desde un carrito")
			.register(registry);
		for (PaymentAttemptResult result : PaymentAttemptResult.values()) {
			this.payments.put(result, Counter.builder("mangateca.payments")
				.description("Intentos de pago, por resultado")
				.tag("outcome", result.name().toLowerCase(Locale.ROOT))
				.register(registry));
		}
		for (CancellationReason reason : CancellationReason.values()) {
			this.cancelled.put(reason, Counter.builder("mangateca.orders.cancelled")
				.description("Ordenes canceladas, por motivo")
				.tag("reason", reason.name().toLowerCase(Locale.ROOT))
				.register(registry));
		}
	}

	void orderPlaced() {
		incrementAfterCommit(this.placed);
	}

	void payment(PaymentAttemptResult result) {
		incrementAfterCommit(this.payments.get(result));
	}

	void cancelled(CancellationReason reason) {
		incrementAfterCommit(this.cancelled.get(reason));
	}

	private static void incrementAfterCommit(Counter counter) {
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

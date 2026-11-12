package com.mangateca.api.order.application;

import java.util.Locale;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.stereotype.Component;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.PaymentAttemptResult;

/**
 * Metricas de negocio de las ordenes (feature 016). Las series se registran a 0 al arrancar y los tags salen
 * solo de enums (nunca datos personales). Una sola clase porque cuatro servicios cancelan con tres motivos.
 */
@Component
class OrderMetrics {

	private final Counter created;

	private final Counter approved;

	private final Counter declined;

	private final Counter[] cancelled;

	OrderMetrics(MeterRegistry registry) {
		this.created = Counter.builder("mangateca.orders.placed")
			.description("Ordenes creadas desde un carrito")
			.register(registry);
		this.approved = payments(registry, PaymentAttemptResult.APPROVED);
		this.declined = payments(registry, PaymentAttemptResult.DECLINED);
		CancellationReason[] reasons = CancellationReason.values();
		this.cancelled = new Counter[reasons.length];
		for (CancellationReason reason : reasons) {
			this.cancelled[reason.ordinal()] = Counter.builder("mangateca.orders.cancelled")
				.description("Ordenes canceladas, por motivo")
				.tag("reason", reason.name().toLowerCase(Locale.ROOT))
				.register(registry);
		}
	}

	private static Counter payments(MeterRegistry registry, PaymentAttemptResult result) {
		return Counter.builder("mangateca.payments")
			.description("Intentos de pago, por resultado")
			.tag("outcome", result.name().toLowerCase(Locale.ROOT))
			.register(registry);
	}

	void orderCreated() {
		this.created.increment();
	}

	void payment(PaymentAttemptResult result) {
		(result == PaymentAttemptResult.APPROVED ? this.approved : this.declined).increment();
	}

	void cancelled(CancellationReason reason) {
		this.cancelled[reason.ordinal()].increment();
	}

}

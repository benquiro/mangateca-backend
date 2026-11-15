package com.mangateca.api.order.application;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.NotificationOutcome;
import com.mangateca.api.order.domain.PaymentAttemptResult;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Métricas de negocio de las órdenes (feature 016, 028 FR-038). Las series se registran a 0 al arrancar y los tags
 * salen solo de enums (nunca datos personales ni del medio de pago). Dentro de una transacción cada contador sube solo
 * tras el commit.
 */
@Component
public class OrderMetrics {

	/**
	 * Se llama {@code placed} y no {@code created} a propósito: el cliente de Prometheus quita el sufijo reservado
	 * {@code _created} y la serie exportada perdería su nombre.
	 */
	private final Counter placed;

	private final Map<PaymentAttemptResult, Counter> payments = new EnumMap<>(PaymentAttemptResult.class);

	private final Map<CancellationReason, Counter> cancelled = new EnumMap<>(CancellationReason.class);

	private final Map<NotificationOutcome, Counter> notifications = new EnumMap<>(NotificationOutcome.class);

	private final Counter invalidNotificationSignature;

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
		for (NotificationOutcome outcome : NotificationOutcome.values()) {
			this.notifications.put(outcome, Counter.builder("mangateca.payments.notifications")
				.description("Notificaciones de pagos, por resultado")
				.tag("outcome", outcome.name().toLowerCase(Locale.ROOT))
				.register(registry));
		}
		this.invalidNotificationSignature = Counter.builder("mangateca.payments.notifications")
			.description("Notificaciones de pagos, por resultado")
			.tag("outcome", "invalid_signature")
			.register(registry);
	}

	public void orderPlaced() {
		incrementAfterCommit(this.placed);
	}

	public void payment(PaymentAttemptResult result) {
		incrementAfterCommit(this.payments.get(result));
	}

	public void cancelled(CancellationReason reason) {
		incrementAfterCommit(this.cancelled.get(reason));
	}

	public void notification(NotificationOutcome outcome) {
		incrementAfterCommit(this.notifications.get(outcome));
	}

	public void invalidNotificationSignature() {
		incrementAfterCommit(this.invalidNotificationSignature);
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

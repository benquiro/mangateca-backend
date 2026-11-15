package com.mangateca.api.order.scheduling;

import com.mangateca.api.order.application.idempotency.PaymentIdempotencyCleanupService;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.application.payment.PaymentNotificationCleanupService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Programa las tareas periódicas del módulo de órdenes (expiración de órdenes y purga de claves de idempotencia de
 * pago). Cada tarea se puede desactivar individualmente en el perfil {@code test}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class OrderSchedulingConfiguration {

	@Bean
	@ConditionalOnBooleanProperty(name = "mangateca.orders.expiration.enabled", havingValue = true,
			matchIfMissing = true)
	OrderExpirationJob orderExpirationJob(OrderExpirationService service) {
		return new OrderExpirationJob(service);
	}

	@Bean
	@ConditionalOnBooleanProperty(name = "mangateca.payments.idempotency.cleanup-enabled", havingValue = true,
			matchIfMissing = true)
	PaymentIdempotencyCleanupJob paymentIdempotencyCleanupJob(PaymentIdempotencyCleanupService service) {
		return new PaymentIdempotencyCleanupJob(service);
	}

	@Bean
	@ConditionalOnBooleanProperty(name = "mangateca.payments.notifications.cleanup-enabled", havingValue = true,
			matchIfMissing = true)
	PaymentNotificationCleanupJob paymentNotificationCleanupJob(PaymentNotificationCleanupService service) {
		return new PaymentNotificationCleanupJob(service);
	}

}

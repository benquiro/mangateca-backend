package com.mangateca.api.order.config;

import com.mangateca.api.order.application.OrderExpirationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Programa la expiración de órdenes (research R7). Se desactiva con {@code mangateca.orders.expiration.enabled=false}
 * (perfil {@code test}), donde los IT llaman a {@link OrderExpirationService#expireDue()} directamente.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "mangateca.orders.expiration.enabled", havingValue = true,
		matchIfMissing = true)
public class OrderSchedulingConfiguration {

	@Bean
	OrderExpirationJob orderExpirationJob(OrderExpirationService service) {
		return new OrderExpirationJob(service);
	}

}

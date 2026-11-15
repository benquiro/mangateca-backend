package com.mangateca.api.cart.scheduling;

import com.mangateca.api.cart.application.AbandonedCartCleanupService;
import com.mangateca.api.cart.config.CartCleanupProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Habilita {@link CartCleanupProperties} y registra el trabajo programado de limpieza salvo que
 * {@code mangateca.cart.cleanup.enabled=false} (perfil {@code test}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CartCleanupProperties.class)
public class CartCleanupSchedulingConfiguration {

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(
            name = "mangateca.cart.cleanup.enabled",
            havingValue = true,
            matchIfMissing = true)
    static class Scheduling {

        @Bean
        AbandonedCartCleanupJob abandonedCartCleanupJob(AbandonedCartCleanupService service) {
            return new AbandonedCartCleanupJob(service);
        }
    }
}

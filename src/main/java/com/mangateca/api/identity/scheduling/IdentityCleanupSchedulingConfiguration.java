package com.mangateca.api.identity.scheduling;

import com.mangateca.api.identity.application.auth.RefreshTokenCleanupService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Registra el trabajo programado de limpieza de refresh tokens salvo que
 * {@code mangateca.identity.refresh-tokens.cleanup-enabled=false} (perfil {@code test}).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(
        name = "mangateca.identity.refresh-tokens.cleanup-enabled",
        havingValue = true,
        matchIfMissing = true)
public class IdentityCleanupSchedulingConfiguration {

    @Bean
    RefreshTokenCleanupJob refreshTokenCleanupJob(RefreshTokenCleanupService service) {
        return new RefreshTokenCleanupJob(service);
    }
}

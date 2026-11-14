package com.mangateca.api.cart.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Propiedades {@code mangateca.cart.cleanup.*} (FR-010, FR-011, data-model §3.2). */
@ConfigurationProperties("mangateca.cart.cleanup")
public record CartCleanupProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("P30D") Duration retention,
        @DefaultValue("0 45 3 * * *") String cron) {

    public CartCleanupProperties {
        if (retention == null || retention.isZero() || retention.isNegative()) {
            throw new IllegalArgumentException("mangateca.cart.cleanup.retention debe ser positivo");
        }
        if (cron == null || cron.isBlank()) {
            throw new IllegalArgumentException("mangateca.cart.cleanup.cron no debe estar vacío");
        }
    }
}

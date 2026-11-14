package com.mangateca.api.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.mangateca.api.cart.config.CartCleanupProperties;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

class CartCleanupPropertiesTests {

    @Test
    @DisplayName("FR-010 / FR-011: valores por defecto de CartCleanupProperties")
    void bindsDefaultCartCleanupValues() {
        CartCleanupProperties properties = Binder.get(new MockEnvironment())
                .bindOrCreate("mangateca.cart.cleanup", CartCleanupProperties.class);

        assertThat(properties.enabled()).isTrue();
        assertThat(properties.retention()).isEqualTo(Duration.ofDays(30));
        assertThat(properties.cron()).isEqualTo("0 45 3 * * *");
    }

    @Test
    @DisplayName("FR-010: retention debe ser estrictamente positivo")
    void rejectsNonPositiveRetention() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CartCleanupProperties(true, null, "0 45 3 * * *"))
                .withMessage("mangateca.cart.cleanup.retention debe ser positivo");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CartCleanupProperties(true, Duration.ZERO, "0 45 3 * * *"))
                .withMessage("mangateca.cart.cleanup.retention debe ser positivo");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CartCleanupProperties(true, Duration.ofDays(-1), "0 45 3 * * *"))
                .withMessage("mangateca.cart.cleanup.retention debe ser positivo");
    }

    @Test
    @DisplayName("FR-010: cron no puede ser nulo ni en blanco")
    void rejectsBlankCron() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CartCleanupProperties(true, Duration.ofDays(30), null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CartCleanupProperties(true, Duration.ofDays(30), "  "));
    }
}

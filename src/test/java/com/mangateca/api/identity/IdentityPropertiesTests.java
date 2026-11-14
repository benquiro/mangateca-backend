package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.mangateca.api.identity.config.IdentityProperties;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

class IdentityPropertiesTests {

    @Test
    @DisplayName("FR-008 / FR-011: valores por defecto de IdentityProperties.RefreshTokens")
    void bindsDefaultRefreshTokenCleanupValues() {
        IdentityProperties properties = Binder.get(new MockEnvironment())
                .bindOrCreate("mangateca.identity", IdentityProperties.class);

        IdentityProperties.RefreshTokens refreshTokens = properties.refreshTokens();
        assertThat(refreshTokens.cleanupEnabled()).isTrue();
        assertThat(refreshTokens.retention()).isEqualTo(Duration.ofDays(7));
        assertThat(refreshTokens.cleanupCron()).isEqualTo("0 30 3 * * *");
    }

    @Test
    @DisplayName("FR-008: retention debe ser estrictamente positivo")
    void rejectsNonPositiveRetention() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new IdentityProperties.RefreshTokens(true, null, "0 30 3 * * *"))
                .withMessageContaining("refresh-tokens.retention");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new IdentityProperties.RefreshTokens(true, Duration.ZERO, "0 30 3 * * *"))
                .withMessageContaining("refresh-tokens.retention");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new IdentityProperties.RefreshTokens(true, Duration.ofSeconds(-1), "0 30 3 * * *"))
                .withMessageContaining("refresh-tokens.retention");
    }

    @Test
    @DisplayName("FR-008: cleanupCron no puede ser nulo ni en blanco")
    void rejectsBlankCleanupCron() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new IdentityProperties.RefreshTokens(true, Duration.ofDays(7), null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new IdentityProperties.RefreshTokens(true, Duration.ofDays(7), "   "));
    }
}

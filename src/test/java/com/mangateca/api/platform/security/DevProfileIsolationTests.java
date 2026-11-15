package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.mangateca.api.identity.config.IdentityProperties;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.identity.web.RefreshCookieFactory;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.env.MockEnvironment;

/**
 * US2 / FR-005..FR-007: aislamiento del perfil {@code dev}, propiedades locales por defecto y preservacion de
 * atributos seguros de la cookie {@code refresh_token}.
 */
class DevProfileIsolationTests {

    @Test
    @DisplayName("US2-4 / FR-006: DevProfileIsolationValidator acepta perfiles unicos o duplicados y rechaza combinaciones con dev")
    void validatesDevProfileExclusivity() {
        assertThatCode(() -> DevProfileIsolationValidator.validate(env())).doesNotThrowAnyException();
        assertThatCode(() -> DevProfileIsolationValidator.validate(env("dev"))).doesNotThrowAnyException();
        assertThatCode(() -> DevProfileIsolationValidator.validate(env("test"))).doesNotThrowAnyException();
        assertThatCode(() -> DevProfileIsolationValidator.validate(env("prod"))).doesNotThrowAnyException();
        assertThatCode(() -> DevProfileIsolationValidator.validate(env("dev", "dev")))
                .doesNotThrowAnyException();
        MockEnvironment withBlank = new MockEnvironment() {
            @Override
            public String[] getActiveProfiles() {
                return new String[] { "dev", "dev", " " };
            }
        };
        assertThatCode(() -> DevProfileIsolationValidator.validate(withBlank))
                .doesNotThrowAnyException();

        for (String[] combo : new String[][] {
            { "dev", "prod" },
            { "prod", "dev" },
            { "dev", "staging" },
            { "dev", "test" }
        }) {
            assertThatIllegalStateException()
                    .isThrownBy(() -> DevProfileIsolationValidator.validate(env(combo)))
                    .withMessageContaining("dev");
        }
    }

    @Test
    @DisplayName("US2-4 / FR-006: JwtKeyConfiguration rechaza claves efimeras si dev se combina con otro perfil")
    void rejectsEphemeralJwtKeysWhenDevCombinedWithAnotherProfile() {
        IdentityProperties properties = new IdentityProperties(
                new IdentityProperties.Jwt("http://localhost:8080", null, null),
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                new IdentityProperties.RefreshCookie("Strict"),
                new IdentityProperties.BootstrapAdmin(null, null));

        assertThatIllegalStateException()
                .isThrownBy(() -> new JwtKeyConfiguration(properties, env("dev", "prod")))
                .withMessageContaining("dev");
    }

    @Test
    @DisplayName("US2-1..US2-3 / FR-005: application-dev.yaml aporta valores locales sin contaminar application.yaml")
    void isolatesDevDefaultsFromBaseConfiguration() {
        Properties dev = loadYaml("application-dev.yaml");
        assertThat(dev.getProperty("mangateca.observability.metrics.password")).isEqualTo("mangateca-local");
        assertThat(dev.getProperty("mangateca.rate-limit.auth-requests-per-minute")).isEqualTo("60");
        assertThat(dev.getProperty("mangateca.rate-limit.general-requests-per-minute")).isEqualTo("600");
        assertThat(dev.getProperty("mangateca.payments.gateway")).isEqualTo("simulated");

        Properties base = loadYaml("application.yaml");
        assertThat(base.getProperty("mangateca.observability.metrics.password")).isNull();
        assertThat(base.getProperty("mangateca.payments.gateway")).isNull();
        assertThat(base.getProperty("mangateca.rate-limit.auth-requests-per-minute")).isEqualTo("10");
        assertThat(base.getProperty("mangateca.rate-limit.general-requests-per-minute")).isEqualTo("120");
    }

    @Test
    @DisplayName("US2-5 / FR-007: RefreshCookieFactory siempre emite y limpia cookies HttpOnly, Secure y SameSite=Strict")
    void keepsStrictSecureHttpOnlyRefreshCookie() {
        IdentityProperties properties = new IdentityProperties(
                new IdentityProperties.Jwt("http://localhost:8080", null, null),
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                new IdentityProperties.RefreshCookie("Strict"),
                new IdentityProperties.BootstrapAdmin(null, null));
        RefreshCookieFactory factory = new RefreshCookieFactory(properties);

        for (ResponseCookie cookie : new ResponseCookie[] { factory.create("opaque-token"), factory.clear() }) {
            assertThat(cookie.getName()).isEqualTo("refresh_token");
            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.isSecure()).isTrue();
            assertThat(cookie.getSameSite()).isEqualTo("Strict");
        }
    }

    private static MockEnvironment env(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    private static Properties loadYaml(String path) {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource(path));
        yaml.afterPropertiesSet();
        Properties properties = yaml.getObject();
        assertThat(properties).isNotNull();
        return properties;
    }
}

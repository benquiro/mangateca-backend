package com.mangateca.api.identity.config;

import java.time.Duration;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/** Propiedades {@code mangateca.identity.*} (contracts/configuration.md). */
@ConfigurationProperties("mangateca.identity")
public record IdentityProperties(
        @DefaultValue Jwt jwt,
        @DefaultValue("PT15M") Duration accessTokenTtl,
        @DefaultValue("P7D") Duration refreshTokenTtl,
        @DefaultValue RefreshCookie refreshCookie,
        @DefaultValue BootstrapAdmin bootstrapAdmin,
        @DefaultValue RefreshTokens refreshTokens,
        @DefaultValue Login login) {

    @ConstructorBinding
    public IdentityProperties {
        requirePositive(accessTokenTtl, "access-token-ttl");
        requirePositive(refreshTokenTtl, "refresh-token-ttl");
    }

    public IdentityProperties(
            Jwt jwt,
            Duration accessTokenTtl,
            Duration refreshTokenTtl,
            RefreshCookie refreshCookie,
            BootstrapAdmin bootstrapAdmin) {
        this(jwt, accessTokenTtl, refreshTokenTtl, refreshCookie, bootstrapAdmin,
                new RefreshTokens(true, Duration.ofDays(7), "0 30 3 * * *"),
                new Login(5, Duration.ofMinutes(15), 20));
    }

    public IdentityProperties(
            Jwt jwt,
            Duration accessTokenTtl,
            Duration refreshTokenTtl,
            RefreshCookie refreshCookie,
            BootstrapAdmin bootstrapAdmin,
            RefreshTokens refreshTokens) {
        this(jwt, accessTokenTtl, refreshTokenTtl, refreshCookie, bootstrapAdmin, refreshTokens,
                new Login(5, Duration.ofMinutes(15), 20));
    }

    private static void requirePositive(@Nullable Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("mangateca.identity." + name + " debe ser positivo");
        }
    }

    /** Emisor, par RSA vigente y clave publica anterior opcional para rotacion (H13). */
    public record Jwt(
            @Nullable String issuer,
            @Nullable Resource privateKeyLocation,
            @Nullable Resource publicKeyLocation,
            @Nullable Resource previousPublicKeyLocation) {

        @ConstructorBinding
        public Jwt {
            issuer = issuer == null || issuer.isBlank() ? null : issuer;
        }

        public Jwt(
                @Nullable String issuer,
                @Nullable Resource privateKeyLocation,
                @Nullable Resource publicKeyLocation) {
            this(issuer, privateKeyLocation, publicKeyLocation, null);
        }
    }

    /** Atributo SameSite de la cookie de refresh: solo Strict, Lax o None. */
    public record RefreshCookie(@DefaultValue("Strict") String sameSite) {

        private static final Set<String> ALLOWED = Set.of("Strict", "Lax", "None");

        public RefreshCookie {
            if (!ALLOWED.contains(sameSite)) {
                throw new IllegalArgumentException(
                        "mangateca.identity.refresh-cookie.same-site debe ser Strict, Lax o None");
            }
        }
    }

    /** Administrador inicial opcional. */
    public record BootstrapAdmin(@Nullable String email, @Nullable String password) {

        @Override
        public String toString() {
            return "BootstrapAdmin[email=" + (email == null ? "null" : "****")
                    + ", password=" + (password == null ? "null" : "****") + "]";
        }
    }

    /** Parámetros de limpieza automática de tokens de renovación expirados (FR-008, FR-011). */
    public record RefreshTokens(
            @DefaultValue("true") boolean cleanupEnabled,
            @DefaultValue("P7D") Duration retention,
            @DefaultValue("0 30 3 * * *") String cleanupCron) {

        public RefreshTokens {
            requirePositive(retention, "refresh-tokens.retention");
            if (cleanupCron == null || cleanupCron.isBlank()) {
                throw new IllegalArgumentException(
                        "mangateca.identity.refresh-tokens.cleanup-cron no debe estar vacío");
            }
        }
    }

    /** Per-(emailHash, clientIp) and distributed brute-force login protection limits (H11). */
    public record Login(
            @DefaultValue("5") int pairMaxFailedAttempts,
            @DefaultValue("PT15M") Duration pairWindow,
            @DefaultValue("20") int globalMaxFailedAttempts) {

        public Login {
            if (pairMaxFailedAttempts <= 0) {
                throw new IllegalArgumentException(
                        "mangateca.identity.login.pair-max-failed-attempts debe ser positivo");
            }
            requirePositive(pairWindow, "login.pair-window");
            if (globalMaxFailedAttempts <= 0) {
                throw new IllegalArgumentException(
                        "mangateca.identity.login.global-max-failed-attempts debe ser positivo");
            }
        }
    }
}

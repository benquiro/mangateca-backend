package com.mangateca.api.identity.config;

import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import com.mangateca.api.identity.application.auth.AccessTokenStateValidator;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Resuelve el par RSA (y la clave publica anterior opcional) y expone JwtEncoder y JwtDecoder (H13). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityProperties.class)
public class JwtKeyConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(JwtKeyConfiguration.class);
    private static final String PRIVATE_VAR = "MANGATECA_IDENTITY_JWT_PRIVATE_KEY_LOCATION";
    private static final String PUBLIC_VAR = "MANGATECA_IDENTITY_JWT_PUBLIC_KEY_LOCATION";
    private static final String PREVIOUS_PUBLIC_VAR =
            "MANGATECA_IDENTITY_JWT_PREVIOUS_PUBLIC_KEY_LOCATION";
    private static final String ISSUER_VAR = "MANGATECA_IDENTITY_JWT_ISSUER";

    private final String issuer;
    private final KeyPair keyPair;
    private final @Nullable RSAPublicKey previousPublicKey;

    public JwtKeyConfiguration(IdentityProperties properties, Environment environment) {
        String configuredIssuer = properties.jwt().issuer();
        if (configuredIssuer == null) {
            throw new IllegalStateException(
                    "Falta el emisor JWT: defina " + ISSUER_VAR + " (mangateca.identity.jwt.issuer).");
        }
        this.issuer = configuredIssuer;
        this.keyPair = resolveKeyPair(properties.jwt(), environment);
        Resource previousLocation = properties.jwt().previousPublicKeyLocation();
        this.previousPublicKey =
                previousLocation == null ? null : loadPublicKey(previousLocation, PREVIOUS_PUBLIC_VAR);
    }

    @Bean
    JwtEncoder jwtEncoder() {
        RSAKey jwk = toJwk((RSAPublicKey) keyPair.getPublic(), (RSAPrivateKey) keyPair.getPrivate());
        return new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(jwk)));
    }

    /**
     * El validador de estado de cuenta (FR-016) es opcional en el cableado: los slices
     * {@code @WebMvcTest} importan esta configuracion sin repositorios y no pasan por el decoder.
     */
    @Bean
    JwtDecoder jwtDecoder(ObjectProvider<AccessTokenStateValidator> stateValidator) {
        List<JWK> verificationKeys = new ArrayList<>();
        verificationKeys.add(toJwk((RSAPublicKey) keyPair.getPublic(), null));
        if (previousPublicKey != null) {
            verificationKeys.add(toJwk(previousPublicKey, null));
        }
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withJwkSource(
                                new ImmutableJWKSet<SecurityContext>(new JWKSet(verificationKeys)))
                        .jwsAlgorithm(SignatureAlgorithm.RS256)
                        .build();
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(JwtValidators.createDefaultWithIssuer(issuer));
        validators.add(
                token -> {
                    List<String> audience = token.getAudience();
                    return audience != null && audience.contains(AccessTokenIssuer.AUDIENCE)
                            ? OAuth2TokenValidatorResult.success()
                            : OAuth2TokenValidatorResult.failure(
                                    new OAuth2Error(
                                            "invalid_token",
                                            "The access token audience is invalid",
                                            null));
                });
        AccessTokenStateValidator state = stateValidator.getIfAvailable();
        if (state != null) {
            validators.add(state);
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    private static KeyPair resolveKeyPair(IdentityProperties.Jwt jwt, Environment environment) {
        validateExclusiveDevProfile(environment);
        Resource privateLocation = jwt.privateKeyLocation();
        Resource publicLocation = jwt.publicKeyLocation();
        if (privateLocation != null && publicLocation != null) {
            return loadKeyPair(privateLocation, publicLocation);
        }
        if (privateLocation == null && publicLocation == null
                && environment.matchesProfiles("dev | test")) {
            LOG.info("Sin claves JWT configuradas: se genera un par RSA 2048 efimero en memoria; "
                    + "los tokens caducaran al reiniciar.");
            return generateEphemeral();
        }
        List<String> missing = new ArrayList<>();
        if (privateLocation == null) {
            missing.add(PRIVATE_VAR);
        }
        if (publicLocation == null) {
            missing.add(PUBLIC_VAR);
        }
        throw new IllegalStateException("Configuracion de claves JWT incompleta: faltan "
                + String.join(" y ", missing) + ".");
    }

    private static void validateExclusiveDevProfile(Environment environment) {
        Set<String> profiles = new LinkedHashSet<>();
        for (String profile : environment.getActiveProfiles()) {
            if (profile != null) {
                String trimmed = profile.trim();
                if (!trimmed.isEmpty()) {
                    profiles.add(trimmed);
                }
            }
        }
        if (profiles.contains("dev") && profiles.size() > 1) {
            throw new IllegalStateException(
                    "El perfil 'dev' es exclusivo de desarrollo local y no puede combinarse con otros perfiles activos: "
                            + String.join(", ", profiles));
        }
    }

    private static KeyPair loadKeyPair(Resource privateLocation, Resource publicLocation) {
        RSAPrivateKey privateKey;
        try (InputStream in = privateLocation.getInputStream()) {
            privateKey = RsaKeyConverters.pkcs8().convert(in);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException(
                    "No se pudo leer la clave privada JWT (" + PRIVATE_VAR + ").", e);
        }
        RSAPublicKey publicKey = loadPublicKey(publicLocation, PUBLIC_VAR);
        if (privateKey == null || !privateKey.getModulus().equals(publicKey.getModulus())) {
            throw new IllegalStateException(
                    "Las claves JWT privada y publica no forman un par RSA.");
        }
        return new KeyPair(publicKey, privateKey);
    }

    private static RSAPublicKey loadPublicKey(Resource location, String envVarName) {
        try (InputStream in = location.getInputStream()) {
            RSAPublicKey key = RsaKeyConverters.x509().convert(in);
            if (key == null) {
                throw new IllegalStateException(
                        "No se pudo leer la clave publica JWT (" + envVarName + ").");
            }
            return key;
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException(
                    "No se pudo leer la clave publica JWT (" + envVarName + ").", e);
        }
    }

    private static RSAKey toJwk(RSAPublicKey publicKey, @Nullable RSAPrivateKey privateKey) {
        RSAKey.Builder builder = new RSAKey.Builder(publicKey);
        if (privateKey != null) {
            builder.privateKey(privateKey);
        }
        try {
            return builder.keyIDFromThumbprint().build();
        } catch (JOSEException e) {
            throw new IllegalStateException(
                    "No se pudo derivar el identificador kid de la clave RSA.", e);
        }
    }

    private static KeyPair generateEphemeral() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA no disponible en la JVM.", e);
        }
    }
}

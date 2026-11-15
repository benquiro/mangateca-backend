package com.mangateca.api.identity.application.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.config.IdentityProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class AccessTokenIssuerTests {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

  @Test
  @DisplayName("FR-010 / H29: el access token lleva sub, roles, aud=mangateca-api y token_version sin claim email")
  void shouldIncludeAudienceAndExcludeEmailClaim() throws Exception {
    UUID userId = UUID.randomUUID();
    AccessTokenIssuer issuer = new AccessTokenIssuer(jwtEncoder(), identityProperties(), CLOCK);

    String token = issuer.issue(userId, Role.ADMIN, 3).value();

    JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();
    assertThat(claims.getSubject()).isEqualTo(userId.toString());
    assertThat(claims.getStringListClaim("roles")).containsExactly("ADMIN");
    assertThat(claims.getAudience()).containsExactly("mangateca-api");
    assertThat(claims.getClaim("email")).isNull();
    assertThat(claims.getIntegerClaim("token_version")).isEqualTo(3);
  }

  private static IdentityProperties identityProperties() {
    return new IdentityProperties(
        new IdentityProperties.Jwt("mangateca-test", null, null),
        Duration.ofMinutes(15),
        Duration.ofDays(7),
        new IdentityProperties.RefreshCookie("Strict"),
        new IdentityProperties.BootstrapAdmin(null, null));
  }

  private static NimbusJwtEncoder jwtEncoder() {
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(2048);
      KeyPair pair = generator.generateKeyPair();
      RSAKey jwk =
          new RSAKey.Builder((RSAPublicKey) pair.getPublic())
              .privateKey((RSAPrivateKey) pair.getPrivate())
              .build();
      return new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(jwk)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

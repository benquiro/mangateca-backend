package com.mangateca.api.identity.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

/** H13: rotacion de claves JWT sin corte mediante kid (thumbprint JWK) y clave publica previa. */
class JwtKeyRotationTests {

  private static final String ISSUER = "https://auth.mangateca.example";
  private static final Clock CLOCK =
      Clock.fixed(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS), ZoneOffset.UTC);

  @TempDir Path tempDir;

  @Test
  @DisplayName("H13: acepta tokens firmados con la clave actual y con la clave previa (dos kid)")
  void acceptsBothCurrentAndPreviousKeyIdsDuringRotation() throws Exception {
    KeyFiles oldKey = writeKeyPair("old");
    KeyFiles newKey = writeKeyPair("new");
    KeyFiles stranger = writeKeyPair("stranger");

    JwtKeyConfiguration oldConfig = config(oldKey.privatePem(), oldKey.publicPem(), null);
    JwtKeyConfiguration rotatedConfig =
        config(newKey.privatePem(), newKey.publicPem(), oldKey.publicPem());

    JwtEncoder oldEncoder = oldConfig.jwtEncoder();
    JwtEncoder newEncoder = rotatedConfig.jwtEncoder();
    JwtEncoder strangerEncoder = config(stranger.privatePem(), stranger.publicPem(), null).jwtEncoder();
    JwtDecoder rotatedDecoder = rotatedConfig.jwtDecoder(emptyProvider());

    String tokenWithOldKid = issueToken(oldEncoder);
    String tokenWithNewKid = issueToken(newEncoder);
    String tokenFromStranger = issueToken(strangerEncoder);

    String oldKid = SignedJWT.parse(tokenWithOldKid).getHeader().getKeyID();
    String newKid = SignedJWT.parse(tokenWithNewKid).getHeader().getKeyID();
    assertThat(oldKid).isNotBlank();
    assertThat(newKid).isNotBlank().isNotEqualTo(oldKid);

    Jwt decodedOld = rotatedDecoder.decode(tokenWithOldKid);
    Jwt decodedNew = rotatedDecoder.decode(tokenWithNewKid);
    assertThat(decodedOld.getSubject()).isNotBlank();
    assertThat(decodedNew.getSubject()).isNotBlank();

    assertThatThrownBy(() -> rotatedDecoder.decode(tokenFromStranger))
        .isInstanceOf(JwtException.class);
  }

  @Test
  @DisplayName("H13: falla al arrancar nombrando MANGATECA_IDENTITY_JWT_PREVIOUS_PUBLIC_KEY_LOCATION si no existe")
  void failsFastWhenPreviousPublicKeyLocationIsUnreadable() throws Exception {
    KeyFiles current = writeKeyPair("current");
    Resource missing = new FileSystemResource(tempDir.resolve("missing-prev.pem"));

    IdentityProperties properties =
        new IdentityProperties(
            new IdentityProperties.Jwt(ISSUER, current.privatePem(), current.publicPem(), missing),
            Duration.ofMinutes(15),
            Duration.ofDays(7),
            new IdentityProperties.RefreshCookie("Strict"),
            new IdentityProperties.BootstrapAdmin(null, null));

    assertThatIllegalStateException()
        .isThrownBy(() -> new JwtKeyConfiguration(properties, new MockEnvironment().withProperty("dummy", "")))
        .withMessageContaining("MANGATECA_IDENTITY_JWT_PREVIOUS_PUBLIC_KEY_LOCATION");
  }

  @Test
  @DisplayName("H29: rechaza tokens sin claim aud o con aud distinto de mangateca-api")
  void rejectsTokensWithMissingOrWrongAudience() throws Exception {
    KeyFiles current = writeKeyPair("aud");
    JwtKeyConfiguration config = config(current.privatePem(), current.publicPem(), null);
    JwtEncoder encoder = config.jwtEncoder();
    JwtDecoder decoder = config.jwtDecoder(emptyProvider());

    Instant issuedAt = CLOCK.instant();
    Instant expiresAt = issuedAt.plusSeconds(300);
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();

    String missingAud =
        encoder
            .encode(
                JwtEncoderParameters.from(
                    header,
                    JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject(UUID.randomUUID().toString())
                        .issuedAt(issuedAt)
                        .expiresAt(expiresAt)
                        .build()))
            .getTokenValue();

    String wrongAud =
        encoder
            .encode(
                JwtEncoderParameters.from(
                    header,
                    JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .audience(List.of("other-service"))
                        .subject(UUID.randomUUID().toString())
                        .issuedAt(issuedAt)
                        .expiresAt(expiresAt)
                        .build()))
            .getTokenValue();

    assertThatThrownBy(() -> decoder.decode(missingAud)).isInstanceOf(JwtException.class);
    assertThatThrownBy(() -> decoder.decode(wrongAud)).isInstanceOf(JwtException.class);
  }

  private JwtKeyConfiguration config(Resource priv, Resource pub, Resource prevPub) {
    IdentityProperties props =
        new IdentityProperties(
            new IdentityProperties.Jwt(ISSUER, priv, pub, prevPub),
            Duration.ofMinutes(15),
            Duration.ofDays(7),
            new IdentityProperties.RefreshCookie("Strict"),
            new IdentityProperties.BootstrapAdmin(null, null));
    return new JwtKeyConfiguration(props, new MockEnvironment());
  }

  private static String issueToken(JwtEncoder encoder) {
    IdentityProperties props =
        new IdentityProperties(
            new IdentityProperties.Jwt(ISSUER, null, null, null),
            Duration.ofMinutes(15),
            Duration.ofDays(7),
            new IdentityProperties.RefreshCookie("Strict"),
            new IdentityProperties.BootstrapAdmin(null, null));
    return new AccessTokenIssuer(encoder, props, CLOCK)
        .issue(UUID.randomUUID(), Role.CUSTOMER, 0)
        .value();
  }

  @Test
  @DisplayName("H29: PasswordEncoder por defecto usa BCrypt coste 12 y detecta hashes antiguos para rehash")
  void defaultPasswordEncoderUsesBcryptCost12() {
    var encoder = new IdentitySecurityConfiguration().passwordEncoder();
    String encoded = encoder.encode("SecretPass123!");
    assertThat(encoded).startsWith("{bcrypt}$2a$12$");
    assertThat(encoder.upgradeEncoding(encoded)).isFalse();
    String legacy =
        "{bcrypt}" + new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(10).encode("SecretPass123!");
    assertThat(encoder.matches("SecretPass123!", legacy)).isTrue();
    assertThat(encoder.upgradeEncoding(legacy)).isTrue();
  }

  private static ObjectProvider<com.mangateca.api.identity.application.auth.AccessTokenStateValidator>
      emptyProvider() {
    return new StaticListableBeanFactory()
        .getBeanProvider(com.mangateca.api.identity.application.auth.AccessTokenStateValidator.class);
  }

  private KeyFiles writeKeyPair(String prefix) throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    KeyPair pair = generator.generateKeyPair();
    Path priv = tempDir.resolve(prefix + "-priv.pem");
    Path pub = tempDir.resolve(prefix + "-pub.pem");
    Files.writeString(
        priv,
        pem("PRIVATE KEY", pair.getPrivate().getEncoded()),
        StandardCharsets.US_ASCII);
    Files.writeString(
        pub,
        pem("PUBLIC KEY", pair.getPublic().getEncoded()),
        StandardCharsets.US_ASCII);
    return new KeyFiles(new FileSystemResource(priv), new FileSystemResource(pub));
  }

  private static String pem(String label, byte[] der) {
    String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
    return "-----BEGIN " + label + "-----\n" + base64 + "\n-----END " + label + "-----\n";
  }

  private record KeyFiles(Resource privatePem, Resource publicPem) {}
}

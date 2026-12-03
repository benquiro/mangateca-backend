package com.mangateca.api;

import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Seguridad de pruebas: no define JwtEncoder ni JwtDecoder (los aporta identity con un par RSA
 * efimero en el perfil test). Expone {@link TestTokens} para acunar tokens de prueba firmados
 * con el JwtEncoder del contexto.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestSecurityConfiguration {

	/**
	 * bcrypt con coste 4 (el mínimo) solo en pruebas: cada registro o login con coste 12 cuesta ~0,25 s. El coste 12
	 * de producción (H29) lo fija {@code JwtKeyRotationTests}.
	 */
	@Bean
	@Primary
	PasswordEncoder testPasswordEncoder() {
		return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(4)));
	}

	@Bean
	TestTokens testTokens(JwtEncoder jwtEncoder, ObjectProvider<JdbcClient> jdbcClient,
			ObjectProvider<TransactionTemplate> transactionTemplate) {
		return new TestTokens(jwtEncoder, jdbcClient.getIfAvailable(), transactionTemplate.getIfAvailable());
	}

	/**
	 * Acuna tokens de prueba con {@code iss = mangateca-test} y {@code aud = mangateca-api} (sin claim {@code email}, H29).
	 */
	public static final class TestTokens {

		public static final String ISSUER = "mangateca-test";

		private static final String SYNTHETIC_DISPLAY_NAME = "__test_token_user__";
		private static final Object SYNTHETIC_USER_LOCK = new Object();

		private final JwtEncoder encoder;
		private final @Nullable JdbcClient jdbc;
		private final @Nullable TransactionTemplate transactions;

		TestTokens(JwtEncoder encoder, @Nullable JdbcClient jdbc, @Nullable TransactionTemplate transactions) {
			this.encoder = encoder;
			this.jdbc = jdbc;
			this.transactions = transactions;
		}

		/** Token valido de 1 hora para el sujeto y roles dados (no crea fila en users). */
		public String token(String subject, List<String> roles) {
			Instant now = Instant.now();
			return token(subject, roles, now, now.plusSeconds(3600));
		}

		/**
		 * Token valido de 1 hora para el sujeto y roles dados, asegurando la cuenta sintetica en {@code users}
		 * para que {@code AccountEmails} resuelva {@code email} sin exponer PII en el JWT (H29).
		 */
		public String token(String subject, List<String> roles, String email) {
			ensureTestUser(subject, roles, email);
			Instant now = Instant.now();
			return encode(this.encoder, ISSUER, subject, roles, now, now.plusSeconds(3600));
		}

		/** Token con {@code iat} y {@code exp} fijados explicitamente. */
		public String token(String subject, List<String> roles, Instant issuedAt, Instant expiresAt) {
			return encode(this.encoder, ISSUER, subject, roles, issuedAt, expiresAt);
		}

		/** Token con emisor arbitrario, firmado con el encoder del contexto. */
		public String tokenWithIssuer(String issuer, String subject, List<String> roles, Instant issuedAt,
				Instant expiresAt) {
			return encode(this.encoder, issuer, subject, roles, issuedAt, expiresAt);
		}

		/** Acuna con un encoder ajeno (p. ej. otra clave) usando el emisor y la audiencia esperados. */
		public static String encode(JwtEncoder encoder, String issuer, String subject, List<String> roles,
				Instant issuedAt, Instant expiresAt) {
			JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.audience(List.of(AccessTokenIssuer.AUDIENCE))
				.subject(subject)
				.issuedAt(issuedAt)
				.expiresAt(expiresAt)
				.claim("roles", roles)
				.build();
			JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
			return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		}

		private void ensureTestUser(String subject, List<String> roles, @Nullable String email) {
			if (this.jdbc == null || email == null || email.isBlank()) {
				return;
			}
			UUID userId;
			try {
				userId = UUID.fromString(subject);
			}
			catch (IllegalArgumentException ignored) {
				return;
			}
			String role = roles.contains("ADMIN") ? "ADMIN" : "CUSTOMER";
			JdbcClient db = this.jdbc;
			synchronized (SYNTHETIC_USER_LOCK) {
				Runnable sync = () -> {
					Integer existing = db.sql("SELECT COUNT(*) FROM users WHERE id = :id")
						.param("id", userId)
						.query(Integer.class)
						.single();
					if (existing != null && existing > 0) {
						return;
					}
					db.sql("DELETE FROM users WHERE lower(email) = lower(:email) AND display_name = :marker")
						.param("email", email)
						.param("marker", SYNTHETIC_DISPLAY_NAME)
						.update();
					Timestamp now = Timestamp.from(Instant.now());
					db.sql("""
							INSERT INTO users (id, email, display_name, password_hash, role, enabled,
								failed_login_attempts, token_version, created_at, updated_at)
							VALUES (:id, :email, :marker, :hash, :role, TRUE, 0, 0, :now, :now)
							ON CONFLICT (id) DO NOTHING
							""")
						.param("id", userId)
						.param("email", email)
						.param("marker", SYNTHETIC_DISPLAY_NAME)
						.param("hash", "{noop}test-token-user")
						.param("role", role)
						.param("now", now)
						.update();
				};
				if (this.transactions != null) {
					this.transactions.executeWithoutResult(status -> sync.run());
				}
				else {
					sync.run();
				}
			}
		}

	}

}

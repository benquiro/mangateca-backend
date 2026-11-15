package com.mangateca.api.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.mangateca.api.ApiApplication;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.TestcontainersConfiguration.DatabaseCoordinates;
import com.mangateca.api.TestcontainersConfiguration.RedisCoordinates;
import com.mangateca.api.cart.config.ShippingProperties;
import com.mangateca.api.identity.config.IdentityProperties;
import com.mangateca.api.mail.config.MailProperties;
import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.platform.cache.CacheProperties;
import com.mangateca.api.platform.observability.ObservabilityProperties;
import com.mangateca.api.platform.security.CorsProperties;
import com.mangateca.api.platform.security.MetricsCollectorProperties;
import com.mangateca.api.platform.security.RateLimitProperties;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contrato de configuracion por variables de entorno de la imagen de contenedor (T010, FR-002, FR-006).
 */
class ImageConfigurationContractIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("FR-002 / FR-006: enlaza exclusivamente las variables documentadas y expone build.version + git.commit.id")
	void shouldBindDocumentedEnvironmentVariablesAndExposeSafeActuatorInfo() throws Exception {
		DatabaseCoordinates db = TestcontainersConfiguration.createIsolatedDatabase();
		RedisCoordinates redis = TestcontainersConfiguration.redisCoordinates();
		KeyPaths keys = writeRsaKeyPair(this.tempDir);

		String issuer = "https://issuer.mangateca.test";
		String webhookSecret = "webhook-secret-with-at-least-thirty-two-bytes";
		String fingerprintSecret = "fingerprint-secret-at-least-thirty-two-bytes";
		String mailHost = "smtp.mangateca.test";
		String mailFrom = "no-reply@mangateca.test";
		String frontendBaseUrl = "https://mangateca.test";
		String corsOrigin = "https://mangateca.test";
		String metricsPassword = "metrics-password-123";
		String shutdownTimeout = "42s";

		Map<String, Object> env = baseProdEnv(db, redis, keys, issuer, webhookSecret, fingerprintSecret, mailHost,
				mailFrom, frontendBaseUrl, corsOrigin, metricsPassword, shutdownTimeout);
		env.put("MANGATECA_PAYMENTS_GATEWAY", "simulated");

		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(ApiApplication.class)
			.web(WebApplicationType.SERVLET)
			.listeners(new IsolatedSystemEnvironmentListener(env))
			.properties("server.port=0", "spring.docker.compose.enabled=false")
			.run()) {

			ConfigurableEnvironment environment = context.getEnvironment();
			assertThat(environment.getProperty("spring.datasource.url")).isEqualTo(db.jdbcUrl());
			assertThat(environment.getProperty("spring.datasource.username")).isEqualTo(db.username());
			assertThat(environment.getProperty("spring.datasource.password")).isEqualTo(db.password());

			DataRedisProperties redisProperties = context.getBean(DataRedisProperties.class);
			assertThat(redisProperties.getHost()).isEqualTo(redis.host());
			assertThat(redisProperties.getPort()).isEqualTo(redis.port());
			assertThat(redisProperties.getPassword()).isEqualTo(redis.password());
			assertThat(redisProperties.getSsl().isEnabled()).isFalse();

			IdentityProperties identityProperties = context.getBean(IdentityProperties.class);
			assertThat(identityProperties.jwt().issuer()).isEqualTo(issuer);
			assertThat(identityProperties.jwt().privateKeyLocation().getURI()).isEqualTo(keys.privateKey().toUri());
			assertThat(identityProperties.jwt().publicKeyLocation().getURI()).isEqualTo(keys.publicKey().toUri());

			PaymentProperties paymentProperties = context.getBean(PaymentProperties.class);
			assertThat(paymentProperties.webhookSecret()).isEqualTo(webhookSecret);
			assertThat(paymentProperties.fingerprintSecret()).isEqualTo(fingerprintSecret);

			assertThat(environment.getProperty("spring.mail.host")).isEqualTo(mailHost);
			assertThat(context.getBean(MailProperties.class).from()).isEqualTo(mailFrom);
			assertThat(environment.getProperty("mangateca.frontend.base-url")).isEqualTo(frontendBaseUrl);

			CorsProperties corsProperties = context.getBean(CorsProperties.class);
			assertThat(corsProperties.allowedOrigins()).containsExactly(corsOrigin);

			assertThat(context.getBean(MetricsCollectorProperties.class).password()).isEqualTo(metricsPassword);
			assertThat(environment.getProperty("server.shutdown")).isEqualTo("graceful");
			assertThat(environment.getProperty("spring.lifecycle.timeout-per-shutdown-phase"))
				.isEqualTo(shutdownTimeout);
			assertThat(environment.getProperty("server.forward-headers-strategy")).isEqualTo("native");
			assertThat(environment.getProperty("server.tomcat.remoteip.internal-proxies")).isEqualTo("10\\.0\\.0\\.1");
			assertThat(environment.getProperty("OTEL_EXPORTER_OTLP_ENDPOINT")).isEqualTo("http://127.0.0.1:4318");
			assertThat(environment.getProperty("management.tracing.sampling.probability")).isEqualTo("0.25");
			assertThat(context.getBean(ObservabilityProperties.class).events().resubmission().maxAttempts())
				.isEqualTo(7);
			assertThat(environment.getProperty("management.opentelemetry.resource-attributes.service.instance.id"))
				.isEqualTo("contract-node-1");
			assertThat(environment.getProperty("spring.mail.port")).isEqualTo("2525");

			ShippingProperties shippingProperties = context.getBean(ShippingProperties.class);
			assertThat(shippingProperties.flatRate()).isEqualByComparingTo(new BigDecimal("4500"));
			assertThat(shippingProperties.freeThreshold()).isEqualByComparingTo(new BigDecimal("60000"));

			assertThat(context.getBean(CacheProperties.class).timeToLive()).isEqualTo(Duration.ofMinutes(15));

			RateLimitProperties rateLimitProperties = context.getBean(RateLimitProperties.class);
			assertThat(rateLimitProperties.authRequestsPerMinute()).isEqualTo(20);
			assertThat(rateLimitProperties.generalRequestsPerMinute()).isEqualTo(240);
			assertThat(rateLimitProperties.passwordRecoveryRequestsPerHour()).isEqualTo(15);

			String port = environment.getProperty("local.server.port");
			HttpResponse<String> response = HttpClient.newHttpClient()
				.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/info")).GET().build(),
						HttpResponse.BodyHandlers.ofString());

			assertThat(response.statusCode()).isEqualTo(200);
			JsonNode info = MAPPER.readTree(response.body());
			assertThat(info.path("build").path("version").asString()).isNotBlank();
			assertThat(info.path("git").path("commit").path("id").asString()).isNotBlank();
			assertThat(info.has("env")).isFalse();
			assertThat(info.has("os")).isFalse();
			assertThat(info.has("java")).isFalse();
			assertThat(info.has("process")).isFalse();
		}
	}

	@Test
	@DisplayName("H01: sin MANGATECA_PAYMENTS_GATEWAY ni adaptador real en producción la aplicación falla al arrancar")
	void shouldFailStartupWithoutPaymentGatewayInProductionDefaults() throws Exception {
		DatabaseCoordinates db = TestcontainersConfiguration.createIsolatedDatabase();
		RedisCoordinates redis = TestcontainersConfiguration.redisCoordinates();
		KeyPaths keys = writeRsaKeyPair(this.tempDir);
		Map<String, Object> env = baseProdEnv(db, redis, keys, "https://issuer.mangateca.test",
				"webhook-secret-with-at-least-thirty-two-bytes", "fingerprint-secret-at-least-thirty-two-bytes",
				"smtp.mangateca.test", "no-reply@mangateca.test",
				"https://mangateca.test", "https://mangateca.test", "metrics-password-123", "42s");

		Throwable thrown = catchThrowable(() -> {
			try (ConfigurableApplicationContext context = new SpringApplicationBuilder(ApiApplication.class)
				.web(WebApplicationType.NONE)
				.listeners(new IsolatedSystemEnvironmentListener(env))
				.properties("spring.docker.compose.enabled=false")
				.run()) {
				assertThat(context.isActive()).isFalse();
			}
		});

		assertThat(thrown).isNotNull();
		assertThat(fullCauseMessage(thrown)).contains("PaymentGateway");
	}

	private static String fullCauseMessage(Throwable throwable) {
		StringBuilder messages = new StringBuilder();
		for (Throwable current = throwable; current != null; current = current.getCause()) {
			if (current.getMessage() != null) {
				messages.append(current.getMessage()).append('\n');
			}
		}
		return messages.toString();
	}

	private static Map<String, Object> baseProdEnv(DatabaseCoordinates db, RedisCoordinates redis, KeyPaths keys,
			String issuer, String webhookSecret, String fingerprintSecret, String mailHost, String mailFrom,
			String frontendBaseUrl, String corsOrigin, String metricsPassword, String shutdownTimeout) {
		Map<String, Object> env = new LinkedHashMap<>();
		env.put("SPRING_DATASOURCE_URL", db.jdbcUrl());
		env.put("SPRING_DATASOURCE_USERNAME", db.username());
		env.put("SPRING_DATASOURCE_PASSWORD", db.password());
		env.put("MANGATECA_REDIS_HOST", redis.host());
		env.put("MANGATECA_REDIS_PASSWORD", redis.password());
		env.put("MANGATECA_REDIS_PORT", String.valueOf(redis.port()));
		env.put("MANGATECA_REDIS_SSL_ENABLED", "false");
		env.put("MANGATECA_IDENTITY_JWT_ISSUER", issuer);
		env.put("MANGATECA_IDENTITY_JWT_PRIVATEKEYLOCATION", keys.privateKey().toUri().toString());
		env.put("MANGATECA_IDENTITY_JWT_PUBLICKEYLOCATION", keys.publicKey().toUri().toString());
		env.put("MANGATECA_PAYMENTS_WEBHOOK_SECRET", webhookSecret);
		env.put("MANGATECA_PAYMENTS_FINGERPRINT_SECRET", fingerprintSecret);
		env.put("SPRING_MAIL_HOST", mailHost);
		env.put("MANGATECA_MAIL_FROM", mailFrom);
		env.put("MANGATECA_FRONTEND_BASE_URL", frontendBaseUrl);
		env.put("MANGATECA_CORS_ALLOWEDORIGINS", corsOrigin);
		env.put("MANGATECA_OBSERVABILITY_METRICS_PASSWORD", metricsPassword);
		env.put("MANGATECA_SHUTDOWN_TIMEOUT", shutdownTimeout);
		env.put("MANGATECA_FORWARD_HEADERS_STRATEGY", "native");
		env.put("MANGATECA_TRUSTED_PROXIES", "10\\.0\\.0\\.1");
		env.put("OTEL_EXPORTER_OTLP_ENDPOINT", "http://127.0.0.1:4318");
		env.put("MANGATECA_TRACING_SAMPLING_PROBABILITY", "0.25");
		env.put("MANGATECA_EVENTS_RESUBMISSION_MAX_ATTEMPTS", "7");
		env.put("HOSTNAME", "contract-node-1");
		env.put("SPRING_MAIL_PORT", "2525");
		env.put("MANGATECA_SHIPPING_FLAT_RATE", "4500");
		env.put("MANGATECA_SHIPPING_FREE_THRESHOLD", "60000");
		env.put("MANGATECA_CACHE_TIME_TO_LIVE", "15m");
		env.put("MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE", "20");
		env.put("MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE", "240");
		env.put("MANGATECA_RATE_LIMIT_PASSWORD_RECOVERY_REQUESTS_PER_HOUR", "15");
		return env;
	}

	private record KeyPaths(Path privateKey, Path publicKey) {
	}

	private static KeyPaths writeRsaKeyPair(Path dir) throws NoSuchAlgorithmException, IOException {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair pair = generator.generateKeyPair();
		Path privateKey = dir.resolve("jwt-private.pem");
		Path publicKey = dir.resolve("jwt-public.pem");
		Files.writeString(privateKey, toPem("PRIVATE KEY", pair.getPrivate().getEncoded()), StandardCharsets.UTF_8);
		Files.writeString(publicKey, toPem("PUBLIC KEY", pair.getPublic().getEncoded()), StandardCharsets.UTF_8);
		return new KeyPaths(privateKey, publicKey);
	}

	private static String toPem(String type, byte[] encoded) {
		String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(encoded);
		return "-----BEGIN " + type + "-----\n" + base64 + "\n-----END " + type + "-----\n";
	}

	private static final class IsolatedSystemEnvironmentListener
			implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

		private final Map<String, Object> env;

		IsolatedSystemEnvironmentListener(Map<String, Object> env) {
			this.env = env;
		}

		@Override
		public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
			ConfigurableEnvironment environment = event.getEnvironment();
			MutablePropertySources sources = environment.getPropertySources();
			Map<String, Object> filteredSysProps = new LinkedHashMap<>(environment.getSystemProperties());
			filteredSysProps.remove("spring.profiles.active");
			sources.replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
					new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
							filteredSysProps));
			sources.replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
					new SystemEnvironmentPropertySource(
							StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, this.env));
		}

		@Override
		public int getOrder() {
			return Ordered.HIGHEST_PRECEDENCE;
		}

	}

}

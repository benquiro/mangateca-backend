package com.mangateca.api.support;

import com.mangateca.api.ApiApplication;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.TestcontainersConfiguration.DatabaseCoordinates;
import com.mangateca.api.TestcontainersConfiguration.RedisCoordinates;
import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import com.mangateca.api.mail.support.RecordingMailSender;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Soporte para lanzar dos contextos de Spring sobre la misma base de datos, el mismo indice logico de Redis y el
 * mismo par de claves JWT (T018, R9). Permite activar cache o tareas programadas por propiedades.
 */
public final class TwoInstances implements AutoCloseable {

	private final ConfigurableApplicationContext a;

	private final ConfigurableApplicationContext b;

	private final DatabaseCoordinates database;

	private final RedisCoordinates redis;

	private final int redisDatabase;

	private TwoInstances(ConfigurableApplicationContext a, ConfigurableApplicationContext b,
			DatabaseCoordinates database, RedisCoordinates redis, int redisDatabase) {
		this.a = a;
		this.b = b;
		this.database = database;
		this.redis = redis;
		this.redisDatabase = redisDatabase;
	}

	public static TwoInstances launch(Path tempDir, Map<String, Object> properties, Class<?>... extraSources)
			throws IOException {
		RedisCoordinates redis = TestcontainersConfiguration.redisCoordinates();
		int redisDatabase = TestcontainersConfiguration.nextRedisDatabase();
		return launchWithRedis(tempDir, redis, redisDatabase, properties, extraSources);
	}

	public static TwoInstances launchWithRedis(Path tempDir, RedisCoordinates redis, int redisDatabase,
			Map<String, Object> properties, Class<?>... extraSources) throws IOException {
		DatabaseCoordinates db = TestcontainersConfiguration.createIsolatedDatabase();
		KeyPaths keys = writeRsaKeyPair(tempDir);
		ConfigurableApplicationContext a = startSingle(db, redis, redisDatabase, keys, properties, extraSources);
		try {
			ConfigurableApplicationContext b = startSingle(db, redis, redisDatabase, keys, properties, extraSources);
			return new TwoInstances(a, b, db, redis, redisDatabase);
		}
		catch (RuntimeException ex) {
			a.close();
			throw ex;
		}
	}

	public static ConfigurableApplicationContext startSingle(DatabaseCoordinates db, RedisCoordinates redis,
			int redisDatabase, KeyPaths keys, Map<String, Object> extraProps, Class<?>... extraSources) {
		Map<String, Object> props = new LinkedHashMap<>();
		props.put("server.port", "0");
		props.put("spring.docker.compose.enabled", "false");
		props.put("spring.datasource.url", db.jdbcUrl());
		props.put("spring.datasource.username", db.username());
		props.put("spring.datasource.password", db.password());
		props.put("mangateca.identity.jwt.private-key-location", keys.privateKey().toUri().toString());
		props.put("mangateca.identity.jwt.public-key-location", keys.publicKey().toUri().toString());
		props.putAll(extraProps);

		List<Class<?>> sources = new ArrayList<>();
		sources.add(ApiApplication.class);
		for (Class<?> source : extraSources) {
			sources.add(source);
		}

		DataRedisConnectionDetails details = standaloneRedis(redis, redisDatabase);
		return new SpringApplicationBuilder(sources.toArray(Class<?>[]::new))
			.profiles("test")
			.web(WebApplicationType.SERVLET)
			.properties(props)
			.initializers(context -> {
				context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("twoInstancesOverrides", props));
				context.getBeanFactory().registerSingleton("redisConnectionDetails", details);
				context.getBeanFactory().registerSingleton("recordingMailSender", new RecordingMailSender());
			})
			.run();
	}

	public static DataRedisConnectionDetails standaloneRedis(RedisCoordinates redis, int database) {
		return new DataRedisConnectionDetails() {
			@Override
			public String getPassword() {
				return redis.password();
			}

			@Override
			public Standalone getStandalone() {
				return Standalone.of(redis.host(), redis.port(), database);
			}
		};
	}

	public static KeyPaths writeRsaKeyPair(Path dir) throws IOException {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			KeyPair pair = generator.generateKeyPair();
			Path privateKey = Files.createTempFile(dir, "jwt-private-", ".pem");
			Path publicKey = Files.createTempFile(dir, "jwt-public-", ".pem");
			Files.writeString(privateKey, toPem("PRIVATE KEY", pair.getPrivate().getEncoded()),
					StandardCharsets.UTF_8);
			Files.writeString(publicKey, toPem("PUBLIC KEY", pair.getPublic().getEncoded()), StandardCharsets.UTF_8);
			return new KeyPaths(privateKey, publicKey);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String toPem(String type, byte[] encoded) {
		String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(encoded);
		return "-----BEGIN " + type + "-----\n" + base64 + "\n-----END " + type + "-----\n";
	}

	public ConfigurableApplicationContext a() {
		return this.a;
	}

	public ConfigurableApplicationContext b() {
		return this.b;
	}

	public int portA() {
		return portOf(this.a);
	}

	public int portB() {
		return portOf(this.b);
	}

	public String baseUrlA() {
		return "http://127.0.0.1:" + portA();
	}

	public String baseUrlB() {
		return "http://127.0.0.1:" + portB();
	}

	public DatabaseCoordinates database() {
		return this.database;
	}

	public RedisCoordinates redis() {
		return this.redis;
	}

	public int redisDatabase() {
		return this.redisDatabase;
	}

	public String token(String subject, List<String> roles, String email) {
		JwtEncoder encoder = this.a.getBean(JwtEncoder.class);
		String issuer = this.a.getEnvironment().getRequiredProperty("mangateca.identity.jwt.issuer");
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(issuer)
			.audience(List.of(AccessTokenIssuer.AUDIENCE))
			.issuedAt(now)
			.expiresAt(now.plus(Duration.ofMinutes(15)))
			.subject(subject)
			.claim("roles", roles)
			.build();
		return encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
	}

	@Override
	public void close() {
		RuntimeException failure = null;
		try {
			this.b.close();
		}
		catch (RuntimeException ex) {
			failure = ex;
		}
		try {
			this.a.close();
		}
		catch (RuntimeException ex) {
			if (failure != null) {
				failure.addSuppressed(ex);
			}
			else {
				failure = ex;
			}
		}
		if (failure != null) {
			throw failure;
		}
	}

	private static int portOf(ConfigurableApplicationContext context) {
		return Integer.parseInt(context.getEnvironment().getRequiredProperty("local.server.port"));
	}

	public record KeyPaths(Path privateKey, Path publicKey) {
	}

}

package com.mangateca.api.platform.sharedstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.mangateca.api.ApiApplication;
import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class SharedStoreStartupIT {

	private static final String REDIS_SECRET = "super-secret-redis-password";

	private static final String DB_SECRET = "super-secret-db-password";

	private static final String WEBHOOK_SECRET = "super-secret-webhook-value-32bytes";

	private static final String METRICS_SECRET = "super-secret-metrics-password";

	@Test
	@DisplayName("FR-012a: sin host ni url de Redis falla el arranque nombrando MANGATECA_REDIS_HOST y sin secretos")
	void shouldFailWhenRedisHostAndUrlMissingWithoutLeakingSecrets() {
		Throwable thrown = catchThrowable(() -> startWithoutServiceConnection(
				"--spring.data.redis.host=",
				"--spring.data.redis.password=" + REDIS_SECRET));

		assertThat(thrown).isNotNull();
		String messages = fullMessage(thrown);
		assertThat(messages).contains("MANGATECA_REDIS_HOST");
		assertNoSecrets(messages);
	}

	@Test
	@DisplayName("FR-012b: con host y sin contraseña fuera de dev falla nombrando MANGATECA_REDIS_PASSWORD")
	void shouldFailOutsideDevWhenRedisPasswordMissing() {
		Throwable thrown = catchThrowable(() -> startWithoutServiceConnection(
				"--spring.data.redis.host=127.0.0.1",
				"--spring.data.redis.password="));

		assertThat(thrown).isNotNull();
		String messages = fullMessage(thrown);
		assertThat(messages).contains("MANGATECA_REDIS_PASSWORD");
		assertNoSecrets(messages);
	}

	@Test
	@DisplayName("FR-012a / T006: con conexión de servicio de Testcontainers la comprobación de host no aplica y arranca")
	void shouldStartWhenServiceConnectionProvidesRedisDetails() {
		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(ApiApplication.class,
				TestcontainersConfiguration.class, TestSecurityConfiguration.class)
			.profiles("test")
			.web(WebApplicationType.NONE)
			.properties("spring.docker.compose.enabled=false")
			.run("--spring.data.redis.host=")) {
			assertThat(context.isActive()).isTrue();
		}
	}

	private static ConfigurableApplicationContext startWithoutServiceConnection(String... args) {
		return new SpringApplicationBuilder(ApiApplication.class, TestSecurityConfiguration.class)
			.profiles("test")
			.web(WebApplicationType.NONE)
			.properties(
					"spring.docker.compose.enabled=false",
					"spring.datasource.url=jdbc:postgresql://127.0.0.1:1/unused",
					"spring.datasource.username=unused-user",
					"spring.datasource.password=" + DB_SECRET,
					"mangateca.payments.webhook-secret=" + WEBHOOK_SECRET,
					"mangateca.observability.metrics.password=" + METRICS_SECRET)
			.run(args);
	}

	private static String fullMessage(Throwable throwable) {
		StringBuilder builder = new StringBuilder();
		for (Throwable current = throwable; current != null; current = current.getCause()) {
			if (current.getMessage() != null) {
				builder.append(current.getMessage()).append('\n');
			}
		}
		return builder.toString();
	}

	private static void assertNoSecrets(String messages) {
		assertThat(messages)
			.doesNotContain(REDIS_SECRET)
			.doesNotContain(DB_SECRET)
			.doesNotContain(WEBHOOK_SECRET)
			.doesNotContain(METRICS_SECRET);
	}

}

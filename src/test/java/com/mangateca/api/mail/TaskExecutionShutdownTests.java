package com.mangateca.api.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.autoconfigure.task.TaskExecutionProperties;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.task.TaskExecutor;

/** H17: Verifica el apagado ordenado de applicationTaskExecutor para no perder correos en vuelo. */
class TaskExecutionShutdownTests {

	@Test
	@DisplayName("H17: application.yaml habilita await-termination=true y espera 20s")
	void shouldBindProductionTaskExecutionShutdown() throws IOException {
		List<PropertySource<?>> sources = new YamlPropertySourceLoader()
			.load("application", new ClassPathResource("application.yaml"));
		Binder binder = new Binder(ConfigurationPropertySources.from(sources));

		TaskExecutionProperties properties = binder.bindOrCreate("spring.task.execution", TaskExecutionProperties.class);

		assertThat(properties.getShutdown().isAwaitTermination()).isTrue();
		assertThat(properties.getShutdown().getAwaitTerminationPeriod()).isEqualTo(Duration.ofSeconds(20));
	}

	@Test
	@DisplayName("H17: application-test.yaml acorta await-termination-period a 2s sin desactivar la espera")
	void shouldBindTestTaskExecutionShutdownOverride() throws IOException {
		YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
		List<PropertySource<?>> sources = new java.util.ArrayList<>();
		sources.addAll(loader.load("application-test", new ClassPathResource("application-test.yaml")));
		sources.addAll(loader.load("application", new ClassPathResource("application.yaml")));
		Iterable<ConfigurationPropertySource> configSources = ConfigurationPropertySources.from(sources);
		Binder binder = new Binder(configSources);

		TaskExecutionProperties properties = binder.bindOrCreate("spring.task.execution", TaskExecutionProperties.class);

		assertThat(properties.getShutdown().isAwaitTermination()).isTrue();
		assertThat(properties.getShutdown().getAwaitTerminationPeriod()).isEqualTo(Duration.ofSeconds(2));
	}

	@Test
	@DisplayName("H17: al cerrar el contexto, applicationTaskExecutor drena tareas ya encoladas tras las activas")
	void shouldDrainQueuedTasksOnContextClose() throws Exception {
		CountDownLatch firstStarted = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		AtomicBoolean queuedFinished = new AtomicBoolean(false);
		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(MinimalTaskConfig.class)
			.web(WebApplicationType.NONE)
			.profiles("test")
			.properties(
					"spring.task.execution.pool.core-size=1",
					"spring.task.execution.pool.max-size=1",
					"spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
							+ "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration")
			.run()) {
			TaskExecutor executor = context.getBean("applicationTaskExecutor", TaskExecutor.class);
			executor.execute(() -> {
				firstStarted.countDown();
				try {
					releaseFirst.await(2, TimeUnit.SECONDS);
					Thread.sleep(150);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
			assertThat(firstStarted.await(2, TimeUnit.SECONDS)).isTrue();
			executor.execute(() -> {
				try {
					Thread.sleep(300);
					queuedFinished.set(true);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
			releaseFirst.countDown();
		}
		assertThat(queuedFinished.get()).isTrue();
	}

	@EnableConfigurationProperties(TaskExecutionProperties.class)
	@org.springframework.context.annotation.Import(TaskExecutionAutoConfiguration.class)
	static class MinimalTaskConfig {

	}

}

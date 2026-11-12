package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.endpoint.web.PathMappedEndpoints;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;

/** Feature 016 US2: sondas liveness/readiness anonimas e info sin datos sensibles. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class HealthProbesIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private ApplicationContext context;

	@Autowired
	private PathMappedEndpoints endpoints;

	private EntityExchangeResult<String> get(String uri) {
		return this.client.get().uri(uri).exchange().returnResult(String.class);
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody());
	}

	@Test
	@DisplayName("FR-012 / FR-013 / FR-016: liveness y readiness anonimas, UP y sin detalles")
	void shouldExposeAnonymousProbes() {
		EntityExchangeResult<String> liveness = get("/actuator/health/liveness");
		EntityExchangeResult<String> readiness = get("/actuator/health/readiness");

		assertThat(liveness.getStatus().value()).isEqualTo(200);
		assertThat(readiness.getStatus().value()).isEqualTo(200);
		assertThat(json(liveness).path("status").asString()).isEqualTo("UP");
		assertThat(json(readiness).path("status").asString()).isEqualTo("UP");
		assertThat(json(readiness).path("components").has("db")).isTrue();
		assertThat(json(readiness).path("components").has("readinessState")).isTrue();
		assertThat(json(liveness).path("components").has("db")).isFalse();
		assertThat(liveness.getResponseBody()).doesNotContain("details");
		assertThat(readiness.getResponseBody()).doesNotContain("details");
	}

	@Test
	@DisplayName("FR-014: un readiness REFUSING_TRAFFIC da 503 y liveness sigue en 200")
	void shouldReflectReadinessState() {
		try {
			AvailabilityChangeEvent.publish(this.context, ReadinessState.REFUSING_TRAFFIC);

			assertThat(get("/actuator/health/readiness").getStatus().value()).isEqualTo(503);
			assertThat(get("/actuator/health/liveness").getStatus().value()).isEqualTo(200);
		}
		finally {
			AvailabilityChangeEvent.publish(this.context, ReadinessState.ACCEPTING_TRAFFIC);
		}
		assertThat(get("/actuator/health/readiness").getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("FR-016a: info publica la version del build, sin env, java, os ni process")
	void shouldExposeBuildInfoOnly() {
		EntityExchangeResult<String> result = get("/actuator/info");

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode info = json(result);
		assertThat(info.path("build").path("version").asString()).isNotBlank();
		for (String key : new String[] { "env", "java", "os", "process" }) {
			assertThat(info.has(key)).as(key).isFalse();
		}
	}

	@Test
	@DisplayName("FR-016a: info publica el commit en modo simple (rama, id y fecha) si el build tiene git.properties")
	void shouldExposeSimpleGitInfo() {
		// pom.xml no falla sin directorio .git (T024): sin git.properties el test se informa como omitido.
		assumeTrue(getClass().getClassLoader().getResource("git.properties") != null,
				"build sin git.properties: no hay commit que publicar");

		JsonNode git = json(get("/actuator/info")).path("git");

		assertThat(git.path("commit").path("id").asString()).isNotBlank();
		assertThat(git.propertyNames()).isSubsetOf("branch", "commit");
		assertThat(git.path("commit").propertyNames()).isSubsetOf("id", "time");
	}

	@Test
	@DisplayName("FR-028: solo health, info y prometheus se exponen por web; env, beans y metrics no")
	void shouldNotExposeSensitiveEndpoints() {
		// Un 401 no distingue «no expuesto» de «expuesto con autenticacion»: se comprueba la exposicion real.
		// prometheus solo aparece con la exportacion de metricas activa (@AutoConfigureMetrics), no en este contexto.
		assertThat(this.endpoints.getAllRootPaths()).contains("health", "info")
			.isSubsetOf("health", "info", "prometheus");
		for (String path : new String[] { "/actuator/env", "/actuator/beans", "/actuator/metrics" }) {
			assertThat(get(path).getStatus().value()).as(path).isIn(401, 404);
		}
	}

	/**
	 * Con el contenedor pausado el socket sigue abierto. Estos limites deciden juntos si readiness cae dentro
	 * de los 10 s de SC-003: Hikari espera 2 s por una conexion y 1 s por su validacion, y pgjdbc espera 1 s
	 * la senal de cancelacion de {@code isValid} (10 s por defecto) y corta un socket mudo a los 5 s. El
	 * margen del socket deja arrancar el contexto (migraciones incluidas) en una maquina de CI lenta.
	 */
	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = { "spring.datasource.hikari.connection-timeout=2000",
					"spring.datasource.hikari.validation-timeout=1000",
					"spring.datasource.hikari.data-source-properties.cancelSignalTimeout=1",
					"spring.datasource.hikari.data-source-properties.socketTimeout=5" })
	@AutoConfigureRestTestClient
	@Import(PausableDatabase.class)
	@DisplayName("Base de datos pausada")
	class DatabaseOutage {

		/** Umbral de SC-003. */
		private static final Duration READINESS_DROP = Duration.ofSeconds(10);

		/** Margen para que Hikari reponga conexiones tras reanudar el contenedor. */
		private static final Duration RECOVERY = Duration.ofSeconds(30);

		/** El contexto anidado reemplaza al exterior (OVERRIDE): tiene su propio cliente con su propio puerto. */
		@Autowired
		private RestTestClient nestedClient;

		@Autowired
		private PostgreSQLContainer container;

		private int status(String uri) {
			return this.nestedClient.get().uri(uri).exchange().returnResult(String.class).getStatus().value();
		}

		@Test
		@DisplayName("FR-014 / SC-003: readiness cae en 10 s con la BD pausada, liveness no, y se recupera sola")
		void shouldFailReadinessWhileDatabaseIsPausedAndRecover() {
			assertThat(status("/actuator/health/readiness")).isEqualTo(200);
			String id = this.container.getContainerId();
			DockerClientFactory.instance().client().pauseContainerCmd(id).exec();
			Throwable failure = null;
			try {
				await().atMost(READINESS_DROP)
					.untilAsserted(() -> assertThat(status("/actuator/health/readiness")).isEqualTo(503));
				assertThat(status("/actuator/health/liveness")).isEqualTo(200);
			}
			catch (Throwable ex) {
				failure = ex;
				throw ex;
			}
			finally {
				unpause(id, failure);
			}
			await().atMost(RECOVERY)
				.untilAsserted(() -> assertThat(status("/actuator/health/readiness")).isEqualTo(200));
		}

		/** Si reanudar falla tras otro fallo, se conserva el original y este queda como suprimido. */
		private static void unpause(String id, Throwable failure) {
			try {
				DockerClientFactory.instance().client().unpauseContainerCmd(id).exec();
			}
			catch (RuntimeException ex) {
				if (failure == null) {
					throw ex;
				}
				failure.addSuppressed(ex);
			}
		}

	}

}

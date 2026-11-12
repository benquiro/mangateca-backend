package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
	@DisplayName("FR-016a: info publica la version del build y el commit, sin env, java, os ni process")
	void shouldExposeBuildInfoOnly() {
		EntityExchangeResult<String> result = get("/actuator/info");

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode info = json(result);
		assertThat(info.path("build").path("version").asString()).isNotBlank();
		if (getClass().getClassLoader().getResource("git.properties") != null) {
			assertThat(info.path("git").path("commit").path("id").asString()).isNotBlank();
		}
		for (String key : new String[] { "env", "java", "os", "process" }) {
			assertThat(info.has(key)).as(key).isFalse();
		}
	}

	@Test
	@DisplayName("FR-028: env, beans y metrics no se exponen")
	void shouldNotExposeSensitiveEndpoints() {
		for (String path : new String[] { "/actuator/env", "/actuator/beans", "/actuator/metrics" }) {
			assertThat(get(path).getStatus().value()).as(path).isIn(401, 404);
		}
	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = { "spring.datasource.hikari.connection-timeout=2000",
					"spring.datasource.hikari.validation-timeout=1000",
					// Con el contenedor pausado el socket sigue abierto: sin estos limites pgjdbc espera hasta 10 s
					// la senal de cancelacion de isValid y la sonda tarda mas que el umbral de SC-003.
					"spring.datasource.hikari.data-source-properties.cancelSignalTimeout=1",
					"spring.datasource.hikari.data-source-properties.socketTimeout=3" })
	@AutoConfigureRestTestClient
	@Import(PausableDatabase.class)
	@DisplayName("Base de datos pausada")
	class DatabaseOutage {

		@Autowired
		private RestTestClient nestedClient;

		@Autowired
		private PostgreSQLContainer container;

		private int readinessStatus() {
			return this.nestedClient.get().uri("/actuator/health/readiness").exchange().returnResult(String.class)
				.getStatus().value();
		}

		private int livenessStatus() {
			return this.nestedClient.get().uri("/actuator/health/liveness").exchange().returnResult(String.class)
				.getStatus().value();
		}

		@Test
		@DisplayName("FR-014 / SC-003: readiness cae en 10 s con la BD pausada, liveness no, y se recupera sola")
		void shouldFailReadinessWhileDatabaseIsPausedAndRecover() {
			assertThat(readinessStatus()).isEqualTo(200);
			String id = this.container.getContainerId();
			DockerClientFactory.instance().client().pauseContainerCmd(id).exec();
			try {
				await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(readinessStatus()).isEqualTo(503));
				assertThat(livenessStatus()).isEqualTo(200);
			}
			finally {
				DockerClientFactory.instance().client().unpauseContainerCmd(id).exec();
			}
			await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(readinessStatus()).isEqualTo(200));
		}

	}

}

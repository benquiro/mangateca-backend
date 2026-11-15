package com.mangateca.api.platform.sharedstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.TestcontainersConfiguration.DatabaseCoordinates;
import com.mangateca.api.TestcontainersConfiguration.RedisCoordinates;
import com.mangateca.api.catalog.application.admin.ProductAdmin;
import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.application.admin.ProductCommand;
import com.mangateca.api.catalog.domain.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.review.support.ReviewTestData;
import com.mangateca.api.support.TwoInstances;
import com.mangateca.api.support.TwoInstances.KeyPaths;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Degradacion ordenada cuando Redis cae y recuperacion limpia al volver (T022, FR-013, FR-014, FR-021, SC-007).
 */
@ExtendWith(OutputCaptureExtension.class)
class SharedStoreDegradationIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String REDIS_DOWN_MSG = "Almacén compartido no disponible: se degrada a base de datos y límite por instancia";

	private static final String REDIS_UP_MSG = "Almacén compartido recuperado";

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("FR-013/FR-014/SC-007: Redis pausado → BD + cuota local, readiness UP, 1 WARN y recuperacion sin datos viejos")
	void shouldDegradeGracefullyWhenRedisIsPausedAndRecoverWithoutStaleCache(CapturedOutput output) throws Exception {
		String password = "degradation-test-pass";
		try (GenericContainer<?> redis = new GenericContainer<>(TestcontainersConfiguration.REDIS_IMAGE)
			.withExposedPorts(6379)
			.withCommand("redis-server", "--requirepass", password, "--databases", "4")) {
			redis.start();

			DatabaseCoordinates db = TestcontainersConfiguration.createIsolatedDatabase();
			RedisCoordinates coords = new RedisCoordinates(redis.getHost(), redis.getMappedPort(6379), password);
			KeyPaths keys = TwoInstances.writeRsaKeyPair(this.tempDir);

			Map<String, Object> props = Map.of(
					"spring.cache.type", "caffeine",
					"mangateca.rate-limit.auth-requests-per-minute", "3",
					"mangateca.rate-limit.general-requests-per-minute", "50",
					"server.forward-headers-strategy", "native",
					"server.tomcat.remoteip.internal-proxies", "127\\.0\\.0\\.1|::1|0:0:0:0:0:0:0:1");

			try (ConfigurableApplicationContext context = TwoInstances.startSingle(db, coords, 0, keys, props)) {
				JdbcClient jdbc = context.getBean(JdbcClient.class);
				CatalogTestData catalog = new CatalogTestData(jdbc);
				ReviewTestData reviews = new ReviewTestData(jdbc);
				catalog.clear();
				reviews.clear();

				UUID publisherId = catalog.publisher("Editorial Degrada");
				UUID authorId = catalog.author("Autor Degrada");
				UUID genreId = catalog.genre("Drama");
				UUID adminId = reviews.admin("Admin Degrada");
				UUID customerId = reviews.customer("Cliente Degrada");
				UUID productId = catalog.product("Titulo Pre-Caida", publisherId)
					.authors(authorId)
					.genres(genreId)
					.insert();
				reviews.review(productId, customerId, 4, "Muy bueno", Instant.parse("2026-11-01T10:00:00Z"));

				String baseUrl = "http://127.0.0.1:" + context.getEnvironment().getRequiredProperty("local.server.port");
				HttpClient http = HttpClient.newHttpClient();
				MeterRegistry registry = context.getBean(MeterRegistry.class);

				// Calentar cache antes de la caida
				JsonNode initial = getProduct(http, baseUrl, productId);
				assertThat(initial.path("title").asString()).isEqualTo("Titulo Pre-Caida");
				assertThat(initial.path("rating").path("count").asLong()).isEqualTo(1L);
				assertThat(registry.get("mangateca.shared_store.available").gauge().value()).isEqualTo(1.0);

				// Pausar Redis
				DockerClientFactory.instance().client().pauseContainerCmd(redis.getContainerId()).exec();

				// Durante la caida: catalogo y calificaciones responden 200 desde BD; readiness sigue UP
				JsonNode duringOutage = getProduct(http, baseUrl, productId);
				assertThat(duringOutage.path("title").asString()).isEqualTo("Titulo Pre-Caida");

				HttpResponse<String> readiness = http.send(
						HttpRequest.newBuilder(URI.create(baseUrl + "/actuator/health/readiness")).GET().build(),
						HttpResponse.BodyHandlers.ofString());
				assertThat(readiness.statusCode()).isEqualTo(200);
				assertThat(MAPPER.readTree(readiness.body()).path("status").asString()).isEqualTo("UP");

				// Cambio en catalogo durante la caida: las lecturas ven el dato nuevo (sin cache)
				ProductAdminService adminService = context.getBean(ProductAdminService.class);
				org.springframework.security.core.context.SecurityContextHolder.getContext()
					.setAuthentication(new org.springframework.security.authentication.TestingAuthenticationToken(
							"admin", "x", "ROLE_ADMIN"));
				try {
					Product current = adminService.get(productId);
					ProductCommand updatedCmd = new ProductCommand(ProductType.MANGA, "Titulo Durante Caida",
							"Sinopsis", Set.of(authorId), publisherId, Set.of(genreId), null, "es", 192,
							LocalDate.of(2024, 1, 15), Money.clp(9990), "https://covers.example/cover.jpg", null,
							null);
					adminService.replace(productId, current.getVersion(), updatedCmd,
							new ProductAdmin(adminId, reviews.email(adminId)));
				}
				finally {
					org.springframework.security.core.context.SecurityContextHolder.clearContext();
				}

				JsonNode afterUpdateInOutage = getProduct(http, baseUrl, productId);
				assertThat(afterUpdateInOutage.path("title").asString()).isEqualTo("Titulo Durante Caida");

				// Limite de peticiones AUTH funciona por instancia sin 503
				for (int i = 0; i < 3; i++) {
					HttpResponse<String> res = postLogin(http, baseUrl, "198.51.100.77");
					assertThat(res.statusCode()).isNotEqualTo(503);
					assertThat(res.statusCode()).isNotEqualTo(429);
				}
				HttpResponse<String> rejected = postLogin(http, baseUrl, "198.51.100.77");
				assertThat(rejected.statusCode()).isEqualTo(429);

				// Metricas y exactamente una WARN sin mensaje de excepcion
				assertThat(registry.get("mangateca.shared_store.available").gauge().value()).isZero();
				assertThat(registry.get("mangateca.shared_store.transitions").tag("state", "down").counter().count())
					.isEqualTo(1.0);
				assertThat(registry.get("mangateca.shared_store.failures")
					.tag("operation", "cache_generation")
					.counter()
					.count()).isPositive();
				assertThat(registry.get("mangateca.shared_store.failures")
					.tag("operation", "cache_invalidation")
					.counter()
					.count()).isPositive();
				assertThat(registry.get("mangateca.shared_store.failures")
					.tag("operation", "rate_limit")
					.counter()
					.count()).isPositive();

				List<JsonNode> downWarnings = parseJsonLogs(output)
					.stream()
					.filter(node -> "WARN".equals(node.path("log").path("level").asString()))
					.filter(node -> REDIS_DOWN_MSG.equals(node.path("message").asString()))
					.toList();
				assertThat(downWarnings).hasSize(1);
				assertThat(downWarnings.getFirst().path("exception").path("type").asString("")).isNotBlank();
				assertThat(downWarnings.getFirst().has("error")).isFalse();

				// Reanudar Redis y esperar recuperacion (> 5s de retryAt)
				DockerClientFactory.instance().client().unpauseContainerCmd(redis.getContainerId()).exec();

				await().atMost(Duration.ofSeconds(12)).pollInterval(Duration.ofMillis(300)).untilAsserted(() -> {
					JsonNode recoveredRead = getProduct(http, baseUrl, productId);
					assertThat(recoveredRead.path("title").asString()).isEqualTo("Titulo Durante Caida");
					assertThat(registry.get("mangateca.shared_store.available").gauge().value()).isEqualTo(1.0);
				});

				// Confirmar WARN de recuperacion y 0 lecturas viejas tras volver Redis
				List<JsonNode> upWarnings = parseJsonLogs(output)
					.stream()
					.filter(node -> "WARN".equals(node.path("log").path("level").asString()))
					.filter(node -> REDIS_UP_MSG.equals(node.path("message").asString()))
					.toList();
				assertThat(upWarnings).hasSize(1);
				assertThat(registry.get("mangateca.shared_store.transitions").tag("state", "up").counter().count())
					.isEqualTo(1.0);

				for (int i = 0; i < 20; i++) {
					assertThat(getProduct(http, baseUrl, productId).path("title").asString())
						.isEqualTo("Titulo Durante Caida");
				}
			}
			finally {
				try {
					DockerClientFactory.instance().client().unpauseContainerCmd(redis.getContainerId()).exec();
				}
				catch (RuntimeException ignored) {
				}
			}
		}
	}

	private static JsonNode getProduct(HttpClient http, String baseUrl, UUID productId) throws Exception {
		HttpResponse<String> response = http.send(
				HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/products/" + productId)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
		return MAPPER.readTree(response.body());
	}

	private static List<JsonNode> parseJsonLogs(CapturedOutput output) {
		return output.getOut()
			.lines()
			.map(String::trim)
			.filter(line -> line.startsWith("{") && line.endsWith("}"))
			.map(MAPPER::readTree)
			.toList();
	}

	private static HttpResponse<String> postLogin(HttpClient http, String baseUrl, String ip) throws Exception {
		return http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/auth/login"))
			.header("Content-Type", "application/json")
			.header("X-Forwarded-For", ip)
			.POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"x@example.com\",\"password\":\"bad-pass-1\"}"))
			.build(), HttpResponse.BodyHandlers.ofString());
	}

}

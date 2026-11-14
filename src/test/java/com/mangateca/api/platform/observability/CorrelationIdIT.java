package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import tools.jackson.databind.JsonNode;

/** Feature 016 US1: identificador de correlacion en cabecera, Problem Details y logs. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, CorrelationIdIT.BoomFilter.class })
@ExtendWith(OutputCaptureExtension.class)
class CorrelationIdIT {

	private static final String UUID_V4 = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$";

	private static final String HEADER = "X-Request-Id";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private EntityExchangeResult<String> get(String uri, String requestId) {
		RestTestClient.RequestHeadersSpec<?> spec = this.client.get().uri(uri);
		if (requestId != null) {
			spec = spec.header(HEADER, requestId);
		}
		return spec.exchange().returnResult(String.class);
	}

	@Test
	@DisplayName("FR-001: sin cabecera la respuesta lleva un UUID v4 generado")
	void shouldGenerateIdWhenAbsent() {
		EntityExchangeResult<String> result = get("/api/v1/products", null);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(result.getResponseHeaders().getFirst(HEADER)).matches(UUID_V4);
	}

	@Test
	@DisplayName("FR-002: un valor valido se devuelve sin cambios, también si se repite")
	void shouldEchoValidValue() {
		assertThat(get("/api/v1/products", "abc-123_x.y").getResponseHeaders().getFirst(HEADER))
			.isEqualTo("abc-123_x.y");
		assertThat(get("/api/v1/products", "repetido-1").getResponseHeaders().getFirst(HEADER))
			.isEqualTo("repetido-1");
		assertThat(get("/api/v1/products", "repetido-1").getResponseHeaders().getFirst(HEADER))
			.isEqualTo("repetido-1");
	}

	@Test
	@DisplayName("FR-002: valores demasiado largos o con caracteres no permitidos se sustituyen y no rompen la petición")
	void shouldReplaceInvalidValues() {
		for (String invalid : List.of("a".repeat(65), "a b", "a/b", "a%b", "a:b")) {
			EntityExchangeResult<String> result = get("/api/v1/products", invalid);

			assertThat(result.getStatus().value()).as(invalid).isEqualTo(200);
			assertThat(result.getResponseHeaders().getFirst(HEADER)).as(invalid).matches(UUID_V4);
		}
	}

	@Test
	@DisplayName("FR-004 / US1-1: un 404 lleva requestId en el Problem Details igual a la cabecera")
	void shouldIncludeRequestIdInNotFound() {
		EntityExchangeResult<String> result = get("/api/v1/products/00000000-0000-0000-0000-000000000000", "nf-1");

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(result.getResponseHeaders().getContentType().toString()).startsWith("application/problem+json");
		assertThat(result.getResponseHeaders().getFirst(HEADER)).isEqualTo("nf-1");
		assertThat(ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody()).path("requestId").asString())
			.isEqualTo("nf-1");
	}

	@Test
	@DisplayName("FR-003: el 401 de seguridad lleva cabecera y requestId")
	void shouldIncludeRequestIdInUnauthorized() {
		EntityExchangeResult<String> result = get("/api/v1/orders", "sec-1");

		assertThat(result.getStatus().value()).isEqualTo(401);
		assertThat(result.getResponseHeaders().getFirst(HEADER)).isEqualTo("sec-1");
		assertThat(ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody()).path("requestId").asString())
			.isEqualTo("sec-1");
	}

	@Test
	@DisplayName("FR-003: el 403 de CORS lleva cabecera y requestId")
	void shouldIncludeRequestIdInCorsRejection() {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/api/v1/products")
			.header(HttpHeaders.ORIGIN, "https://evil.example")
			.header(HEADER, "cors-1")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(403);
		assertThat(result.getResponseHeaders().getFirst(HEADER)).isEqualTo("cors-1");
		assertThat(ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody()).path("requestId").asString())
			.isEqualTo("cors-1");
	}

	@Test
	@DisplayName("FR-004: un 400 por JSON malformado lleva cabecera y requestId")
	void shouldIncludeRequestIdInBadRequest() {
		Session session = identity().registerAndLogin();

		EntityExchangeResult<String> result = this.client.post()
			.uri("/api/v1/users/me/addresses")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.accessToken())
			.header(HEADER, "bad-1")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{no-json")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(result.getResponseHeaders().getFirst(HEADER)).isEqualTo("bad-1");
		assertThat(ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody()).path("requestId").asString())
			.isEqualTo("bad-1");
	}

	@Test
	@DisplayName("FR-003: un error 500 del error dispatch conserva el requestId de la petición original")
	void shouldKeepRequestIdOnErrorDispatch() {
		EntityExchangeResult<String> result = get("/test/boom", "boom-1");

		assertThat(result.getStatus().value()).isEqualTo(500);
		assertThat(result.getResponseHeaders().getFirst(HEADER)).isEqualTo("boom-1");
		assertThat(ObservabilityTestSupport.MAPPER.readTree(result.getResponseBody()).path("requestId").asString())
			.isEqualTo("boom-1");
	}

	@Test
	@DisplayName("FR-001: las sondas de Actuator también llevan la cabecera")
	void shouldIncludeHeaderOnHealth() {
		assertThat(get("/actuator/health", null).getResponseHeaders().getFirst(HEADER)).matches(UUID_V4);
	}

	private IdentityTestClient identity() {
		return new IdentityTestClient(this.client, this.userRepository, this.transactionTemplate);
	}

	/** Filtro de prueba, posterior al de correlacion, que lanza para {@code /test/boom}. */
	@TestConfiguration(proxyBeanMethods = false)
	static class BoomFilter {

		@Bean
		FilterRegistrationBean<Filter> boomFilterRegistration() {
			Filter filter = (request, response, chain) -> {
				if (request instanceof HttpServletRequest http && "/test/boom".equals(http.getRequestURI())
						&& http.getDispatcherType() == DispatcherType.REQUEST) {
					throw new IllegalStateException("boom");
				}
				chain.doFilter(request, response);
			};
			FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>(filter);
			registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
			registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST));
			return registration;
		}

	}

	@Nested
	@DisplayName("Logs")
	class Logs {

		private static List<JsonNode> awaitAccessLogs(CapturedOutput output, String requestId) {
			return await().atMost(5, TimeUnit.SECONDS)
				.until(() -> LogLines.withRequestId(output, requestId)
					.stream()
					.filter(line -> "com.mangateca.api.access".equals(LogLines.field(line, "log.logger")))
					.toList(), lines -> !lines.isEmpty());
		}

		@Test
		@DisplayName("FR-005 / FR-009: una linea de acceso por peticion, sin query string")
		void shouldWriteOneAccessLine(CapturedOutput output) {
			get("/api/v1/products?page=0&size=5", "log-1");

			List<JsonNode> access = awaitAccessLogs(output, "log-1");
			assertThat(access).hasSize(1);
			JsonNode line = access.get(0);
			assertThat(LogLines.field(line, "http.route")).isEqualTo("/api/v1/products");
			assertThat(LogLines.field(line, "http.method")).isEqualTo("GET");
			assertThat(LogLines.field(line, "http.status")).isEqualTo("200");
			assertThat(Long.parseLong(LogLines.field(line, "duration_ms"))).isGreaterThanOrEqualTo(0);
			assertThat(output.getAll()).doesNotContain("size=5");
		}

		@Test
		@DisplayName("FR-009: una ruta sin coincidencia se registra como UNKNOWN")
		void shouldMapUnmatchedRouteToUnknown(CapturedOutput output) {
			get("/api/v1/nope/123", "log-404");

			List<JsonNode> access = awaitAccessLogs(output, "log-404");
			assertThat(access).hasSize(1);
			assertThat(LogLines.field(access.get(0), "http.route")).isEqualTo("UNKNOWN");
			assertThat(output.getAll()).doesNotContain("/api/v1/nope/123\"}");
		}

		@Test
		@DisplayName("FR-009: las sondas de salud no generan linea de acceso")
		void shouldNotLogHealthProbes(CapturedOutput output) {
			get("/actuator/health", "health-1");
			get("/actuator/health/liveness", "health-2");

			assertThat(LogLines.fromLogger(output, "com.mangateca.api.access"))
				.noneMatch(line -> LogLines.field(line, "requestId") != null
						&& LogLines.field(line, "requestId").startsWith("health-"));
		}

		@Test
		@DisplayName("SC-001: las lineas con un requestId son solo de esa peticion")
		void shouldNotMixRequests(CapturedOutput output) {
			get("/api/v1/products", "iso-1");
			get("/api/v1/products", "iso-2");

			assertThat(awaitAccessLogs(output, "iso-1")).isNotEmpty();
			assertThat(awaitAccessLogs(output, "iso-2")).isNotEmpty();
			List<JsonNode> first = LogLines.withRequestId(output, "iso-1");
			assertThat(first).isNotEmpty();
			assertThat(first).allMatch(line -> LogLines.field(line, "message") == null
					|| !LogLines.field(line, "message").contains("iso-2"));
			assertThat(LogLines.withRequestId(output, "iso-2")).isNotEmpty();
		}

		@Test
		@DisplayName("FR-008: la linea de acceso de un cliente autenticado lleva userId y nunca su correo")
		void shouldLogUserIdButNotEmail(CapturedOutput output) {
			Session session = identity().registerAndLogin();

			EntityExchangeResult<String> result = CorrelationIdIT.this.client.get()
				.uri("/api/v1/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.accessToken())
				.header(HEADER, "user-1")
				.exchange()
				.returnResult(String.class);

			assertThat(result.getStatus().value()).isEqualTo(200);
			List<JsonNode> access = awaitAccessLogs(output, "user-1");
			assertThat(access).hasSize(1);
			assertThat(LogLines.field(access.get(0), "userId")).isEqualTo(session.userId().toString());
			assertThat(output.getAll()).doesNotContain(session.email());
		}

		@Test
		@DisplayName("FR-006 / US1-5: la linea del oyente asincrono lleva el requestId de la petición que creó el producto")
		void shouldPropagateRequestIdToAsyncListener(CapturedOutput output) {
			ObservabilityTestSupport support = new ObservabilityTestSupport(CorrelationIdIT.this.client,
					CorrelationIdIT.this.tokens, CorrelationIdIT.this.jdbc);

			UUID productId = support.createProduct("alta-1");

			await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(LogLines.withRequestId(output, "alta-1"))
				.anyMatch(line -> {
					String message = LogLines.field(line, "message");
					return message != null && message.contains("Stock level initialized for product " + productId);
				}));
		}

	}

	/** Evento y oyente de prueba para la propagacion en ejecuciones programadas. */
	record ScheduledPing(String marker) {
	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = "mangateca.observability.events.scheduling.enabled=true")
	@AutoConfigureRestTestClient
	@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, ScheduledProbe.class })
	@DisplayName("Ejecuciones programadas")
	class ScheduledRuns {

		@Autowired
		private ScheduledProbe probe;

		@Test
		@DisplayName("FR-007: cada ejecucion programada tiene su requestId y su oyente comparte el de la ejecucion")
		void shouldGiveEachExecutionItsOwnRequestId() {
			await().atMost(15, TimeUnit.SECONDS)
				.untilAsserted(() -> assertThat(this.probe.listenerIds()).hasSizeGreaterThanOrEqualTo(2));

			assertThat(this.probe.executionIds()).hasSizeGreaterThanOrEqualTo(2).doesNotContainNull();
			assertThat(this.probe.executionIds().stream().distinct().count()).isGreaterThanOrEqualTo(2);
			String first = this.probe.listenerIds().get(0);
			assertThat(this.probe.executionIds()).contains(first);
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ScheduledProbe {

		final List<String> executionIds = new CopyOnWriteArrayList<>();

		final List<String> listenerIds = new CopyOnWriteArrayList<>();

		@Autowired
		private org.springframework.context.ApplicationEventPublisher publisher;

		@Autowired
		private TransactionTemplate transactionTemplate;

		// Metodos de acceso: el bean esta proxificado (CGLIB), los campos del proxy son null.
		List<String> executionIds() {
			return this.executionIds;
		}

		List<String> listenerIds() {
			return this.listenerIds;
		}

		@Scheduled(fixedDelay = 200)
		void run() {
			String id = MDC.get("requestId");
			this.executionIds.add(id);
			this.transactionTemplate.executeWithoutResult(status -> this.publisher.publishEvent(new ScheduledPing(id)));
		}

		@ApplicationModuleListener
		void on(ScheduledPing ping) {
			this.listenerIds.add(MDC.get("requestId"));
		}

	}

}

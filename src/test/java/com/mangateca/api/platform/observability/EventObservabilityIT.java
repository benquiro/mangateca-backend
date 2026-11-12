package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.ProductCreated;
import com.mangateca.api.identity.support.IdentityTestClient;
import tools.jackson.databind.JsonNode;

/** Feature 016 US4: metricas, log de fallo y limpieza de las publicaciones de eventos. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, FailingProductListener.class })
@ExtendWith(OutputCaptureExtension.class)
class EventObservabilityIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MeterRegistry registry;

	@Autowired
	private EventPublicationMetrics metrics;

	@Autowired
	private EventPublicationCleanupJob cleanupJob;

	@Autowired
	private ApplicationEventPublisher eventPublisher;

	@Autowired
	private com.mangateca.api.identity.domain.UserRepository userRepository;

	@Autowired
	private org.springframework.transaction.support.TransactionTemplate transactionTemplate;

	/** Oyente ficticio de las filas que este test inserta a mano; {@link #cleanUp()} las borra aunque falle. */
	private static final String TEST_LISTENER = "event-observability-test-listener";

	/** Tipo ficticio para los contadores de los tests de marca: ninguna publicacion real lo usa. */
	private static final String PROBE_TYPE = "com.mangateca.api.platform.observability.WatermarkProbe";

	@AfterEach
	void cleanUp() {
		FailingProductListener.ACTIVE.set(false);
		this.jdbc.update("DELETE FROM event_publication WHERE completion_date IS NULL AND listener_id LIKE ?",
				"%FailingProductListener%");
		this.jdbc.update("DELETE FROM event_publication WHERE listener_id = ?", TEST_LISTENER);
	}

	private double count(String name, String type) {
		Counter counter = this.registry.find(name).tag("type", type).counter();
		return (counter == null) ? 0 : counter.count();
	}

	private double gauge(String name) {
		Gauge gauge = this.registry.find(name).gauge();
		assertThat(gauge).as(name).isNotNull();
		return gauge.value();
	}

	private ObservabilityTestSupport support() {
		return new ObservabilityTestSupport(this.client, this.tokens, this.jdbcClient);
	}

	@Test
	@DisplayName("FR-023 / US4-1: se cuentan publicados y completados por tipo; un evento sin oyentes no se completa")
	void shouldCountPublishedAndCompletedEvents() {
		this.metrics.refresh();
		double published = count("mangateca.events.published", "ProductCreated");
		double completed = count("mangateca.events.completed", "ProductCreated");

		support().createProduct(null);

		assertThat(count("mangateca.events.published", "ProductCreated")).isEqualTo(published + 1);
		// Una publicacion por oyente: el de inventario y FailingProductListener (importado e inactivo, completa).
		int productCreatedListeners = 2;
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			this.metrics.refresh();
			assertThat(count("mangateca.events.completed", "ProductCreated"))
				.isGreaterThanOrEqualTo(completed + productCreatedListeners);
		});

		double userPublished = count("mangateca.events.published", "UserRegistered");
		double userCompleted = count("mangateca.events.completed", "UserRegistered");
		new IdentityTestClient(this.client, this.userRepository, this.transactionTemplate).registerAndLogin();
		this.metrics.refresh();

		assertThat(count("mangateca.events.published", "UserRegistered")).isEqualTo(userPublished + 1);
		assertThat(count("mangateca.events.completed", "UserRegistered")).isEqualTo(userCompleted);
	}

	@Test
	@DisplayName("FR-024 / FR-025 / FR-015: un oyente que falla deja una pendiente, una sola línea ERROR sin contenido y readiness UP")
	void shouldReportFailingListener(CapturedOutput output) {
		this.metrics.refresh();
		double pendingBefore = gauge("mangateca.events.pending");
		FailingProductListener.ACTIVE.set(true);

		UUID productId = support().createProduct("evt-fail-1");

		await().atMost(Duration.ofSeconds(10))
			.untilAsserted(() -> assertThat(errorLines(output)).hasSize(1));
		this.metrics.refresh();
		assertThat(gauge("mangateca.events.pending")).isEqualTo(pendingBefore + 1);
		assertThat(gauge("mangateca.events.pending.oldest.age")).isGreaterThan(0);

		JsonNode line = errorLines(output).get(0);
		assertThat(LogLines.field(line, "eventType")).isEqualTo("ProductCreated");
		assertThat(LogLines.field(line, "module")).isEqualTo("platform");
		assertThat(LogLines.field(line, "exceptionClass")).isEqualTo("java.lang.IllegalStateException");
		assertThat(LogLines.field(line, "requestId")).isEqualTo("evt-fail-1");
		assertThat(output.getAll()).doesNotContain("SENTINEL-");
		assertThat(LogLines.parse(output)
			.stream()
			.filter(l -> List.of("ERROR", "WARN").contains(LogLines.field(l, "log.level")))
			.map(l -> l.toString())).noneMatch(text -> text.contains(productId.toString()));

		assertThat(this.client.get().uri("/actuator/health/readiness").exchange().returnResult(String.class)
			.getStatus().value()).isEqualTo(200);
	}

	private static List<JsonNode> errorLines(CapturedOutput output) {
		return LogLines.parse(output)
			.stream()
			.filter(l -> "ERROR".equals(LogLines.field(l, "log.level")))
			.filter(l -> LogLines.field(l, "message") != null
					&& LogLines.field(l, "message").startsWith("Fallo al procesar evento"))
			.toList();
	}

	@Test
	@DisplayName("FR-026a / US4-6: la limpieza borra solo las completadas de más de 7 días")
	void shouldDeleteOnlyOldCompletedPublications() {
		UUID old = insert("now() - interval '8 days'", "now() - interval '8 days'");
		UUID recent = insert("now() - interval '6 days'", "now() - interval '6 days'");
		UUID pending = insert("now() - interval '8 days'", null);
		this.metrics.refresh();
		double completedBefore = count("mangateca.events.completed", "ProductCreated");

		this.cleanupJob.run();

		assertThat(exists(old)).isFalse();
		assertThat(exists(recent)).isTrue();
		assertThat(exists(pending)).isTrue();
		this.metrics.refresh();
		assertThat(count("mangateca.events.completed", "ProductCreated")).isGreaterThanOrEqualTo(completedBefore);
	}

	@Test
	@DisplayName("FR-023: un evento publicado en una transacción revertida no se cuenta como publicado")
	void shouldNotCountEventPublishedInRolledBackTransaction() {
		double published = count("mangateca.events.published", "ProductCreated");

		this.transactionTemplate.executeWithoutResult(status -> {
			this.eventPublisher.publishEvent(new ProductCreated(UUID.randomUUID(), Instant.now()));
			status.setRollbackOnly();
		});

		assertThat(count("mangateca.events.published", "ProductCreated")).isEqualTo(published);
	}

	@Test
	@DisplayName("FR-023: tras arrancar no se suman las publicaciones completadas antes del arranque")
	void shouldNotReplayCompletionsFromBeforeStartup() {
		insert(PROBE_TYPE, Instant.now().minusSeconds(120), Instant.now().minusSeconds(60));
		insert(PROBE_TYPE, Instant.now().minusSeconds(60), Instant.now().minusSeconds(1));
		MeterRegistry fresh = new SimpleMeterRegistry();

		new EventPublicationMetrics(this.jdbcClient, fresh).refresh();

		assertThat(fresh.find("mangateca.events.completed").tag("type", "WatermarkProbe").counter()).isNull();
	}

	@Test
	@DisplayName("FR-023: una completada confirmada tarde con fecha anterior a la marca cuenta, y ninguna dos veces")
	void shouldCountLateCompletionsExactlyOnce() {
		MeterRegistry fresh = new SimpleMeterRegistry();
		EventPublicationMetrics probe = new EventPublicationMetrics(this.jdbcClient, fresh);
		Instant start = Instant.now();
		insert(PROBE_TYPE, start, start.plusSeconds(2));
		insert(PROBE_TYPE, start, start.plusSeconds(3));
		probe.refresh();
		assertThat(fresh.get("mangateca.events.completed").tag("type", "WatermarkProbe").counter().count())
			.isEqualTo(2);

		insert(PROBE_TYPE, start, start.plusSeconds(1));
		probe.refresh();
		probe.refresh();

		assertThat(fresh.get("mangateca.events.completed").tag("type", "WatermarkProbe").counter().count())
			.isEqualTo(3);
	}

	private UUID insert(String publicationDate, String completionDate) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO event_publication (id, listener_id, event_type, serialized_event, "
				+ "publication_date, completion_date) VALUES (?, ?, ?, ?, " + publicationDate + ", "
				+ ((completionDate == null) ? "NULL" : completionDate) + ")", id, TEST_LISTENER,
				"com.mangateca.api.catalog.ProductCreated", "{}");
		return id;
	}

	private void insert(String eventType, Instant publishedAt, Instant completedAt) {
		this.jdbc.update("INSERT INTO event_publication (id, listener_id, event_type, serialized_event, "
				+ "publication_date, completion_date) VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), TEST_LISTENER,
				eventType, "{}", Timestamp.from(publishedAt), Timestamp.from(completedAt));
	}

	private boolean exists(UUID id) {
		Integer count = this.jdbc.queryForObject("SELECT count(*) FROM event_publication WHERE id = ?",
				Integer.class, id);
		return count != null && count > 0;
	}

}

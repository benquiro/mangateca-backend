package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.catalog.application.admin.ProductAdmin;
import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.application.admin.ProductCommand;
import com.mangateca.api.catalog.domain.Money;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.support.TwoInstances;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Reenvio coordinado de publicaciones de eventos fallidas entre varias instancias (T025, US2-5, FR-018, FR-020).
 * Sustituye a {@code EventRepublicationIT} al reemplazar el reenvio al arrancar por la tarea bloqueada en ambas instancias.
 */
class EventPublicationResubmissionIT {

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("FR-018/FR-020: una publicacion FAILED >= 1 min se reenvia una sola vez; max-attempts y PROCESSING reciente se respetan")
	void shouldResubmitFailedPublicationsOnceAndRespectMaxAttemptsAndProcessingStaleness() throws Exception {
		Map<String, Object> props = Map.of(
				"mangateca.observability.events.scheduling.enabled", "true",
				"mangateca.observability.events.resubmission.max-attempts", "2");

		try (TwoInstances two = TwoInstances.launch(this.tempDir, props, FailingProductListener.class);
				ExecutorService executor = Executors.newFixedThreadPool(2)) {

			JdbcTemplate jdbc = two.a().getBean(JdbcTemplate.class);
			JdbcClient client = two.a().getBean(JdbcClient.class);

			// 1. Generar una publicacion FAILED real via FailingProductListener
			FailingProductListener.ACTIVE.set(true);
			UUID productId;
			try {
				productId = createProduct(two, client);
				await().atMost(Duration.ofSeconds(10))
					.untilAsserted(() -> assertThat(failingPendingCount(jdbc)).isEqualTo(1));
			}
			finally {
				SecurityContextHolder.clearContext();
				FailingProductListener.ACTIVE.set(false);
			}

			String sampleSerialized = jdbc.queryForObject(
					"SELECT serialized_event FROM event_publication WHERE listener_id LIKE '%FailingProductListener%' LIMIT 1",
					String.class);
			String sampleEventType = jdbc.queryForObject(
					"SELECT event_type FROM event_publication WHERE listener_id LIKE '%FailingProductListener%' LIMIT 1",
					String.class);

			// Marcar la publicacion como FAILED con antiguedad >= 1 min e intentos = 1
			jdbc.update("""
					UPDATE event_publication
					SET status = 'FAILED',
					    completion_attempts = 1,
					    publication_date = now() - interval '5 minutes',
					    last_resubmission_date = now() - interval '5 minutes'
					WHERE listener_id LIKE '%FailingProductListener%'
					""");

			// 2. Insertar una publicacion FAILED que ya alcanzo max-attempts (2)
			UUID exhaustedId = UUID.randomUUID();
			jdbc.update("""
					INSERT INTO event_publication (id, listener_id, event_type, serialized_event, publication_date,
					    completion_date, status, completion_attempts, last_resubmission_date)
					VALUES (?, ?, ?, ?, now() - interval '10 minutes', NULL, 'FAILED', 2, now() - interval '5 minutes')
					""", exhaustedId, "com.mangateca.api.test.ExhaustedListener", sampleEventType, sampleSerialized);

			// 3. Insertar una publicacion PROCESSING reciente de otra instancia (< 10 min)
			UUID processingId = UUID.randomUUID();
			jdbc.update("""
					INSERT INTO event_publication (id, listener_id, event_type, serialized_event, publication_date,
					    completion_date, status, completion_attempts, last_resubmission_date)
					VALUES (?, ?, ?, ?, now() - interval '30 seconds', NULL, 'PROCESSING', 1, now() - interval '30 seconds')
					""", processingId, "com.mangateca.api.test.ProcessingListener", sampleEventType, sampleSerialized);

			// Ejecutar reenvio a la vez en A y B
			EventPublicationResubmissionJob jobA = two.a().getBean(EventPublicationResubmissionJob.class);
			EventPublicationResubmissionJob jobB = two.b().getBean(EventPublicationResubmissionJob.class);
			CyclicBarrier barrier = new CyclicBarrier(2);
			Future<Void> fA = executor.submit((Callable<Void>) () -> {
				barrier.await();
				jobA.run();
				return null;
			});
			Future<Void> fB = executor.submit((Callable<Void>) () -> {
				barrier.await();
				jobB.run();
				return null;
			});
			fA.get();
			fB.get();

			// La publicacion FAILED elegible se completo exactamente una vez
			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				assertThat(failingPendingCount(jdbc)).isZero();
				assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_levels WHERE product_id = ?", Integer.class,
						productId))
					.isEqualTo(1);
			});

			// La que supero max-attempts sigue FAILED con 2 intentos
			Map<String, Object> exhaustedRow = jdbc.queryForMap(
					"SELECT status, completion_attempts, completion_date FROM event_publication WHERE id = ?",
					exhaustedId);
			assertThat(exhaustedRow.get("status")).isEqualTo("FAILED");
			assertThat(((Number) exhaustedRow.get("completion_attempts")).intValue()).isEqualTo(2);
			assertThat(exhaustedRow.get("completion_date")).isNull();

			// La PROCESSING reciente no se toco
			Map<String, Object> processingRow = jdbc.queryForMap(
					"SELECT status, completion_attempts, completion_date FROM event_publication WHERE id = ?",
					processingId);
			assertThat(processingRow.get("status")).isEqualTo("PROCESSING");
			assertThat(((Number) processingRow.get("completion_attempts")).intValue()).isEqualTo(1);
			assertThat(processingRow.get("completion_date")).isNull();
		}
	}

	private static int failingPendingCount(JdbcTemplate jdbc) {
		Integer count = jdbc.queryForObject(
				"SELECT count(*) FROM event_publication WHERE completion_date IS NULL AND listener_id LIKE '%FailingProductListener%'",
				Integer.class);
		return (count == null) ? 0 : count;
	}

	private static UUID createProduct(TwoInstances two, JdbcClient client) {
		CatalogTestData data = new CatalogTestData(client);
		String suffix = UUID.randomUUID().toString();
		UUID publisher = data.publisher("Editorial " + suffix);
		UUID author = data.author("Autor " + suffix);
		UUID genre = data.genre("Genero " + suffix);
		ProductCommand command = new ProductCommand(ProductType.MANGA, "Producto " + suffix, "Sinopsis",
				Set.of(author), publisher, Set.of(genre), null, "es", 192, LocalDate.of(2024, 1, 15),
				Money.clp(9990), "https://covers.example/cover.jpg", null, null);
		SecurityContextHolder.getContext()
			.setAuthentication(new TestingAuthenticationToken("admin", "x", "ROLE_ADMIN"));
		return two.a()
			.getBean(ProductAdminService.class)
			.create(command, new ProductAdmin(UUID.randomUUID(), "admin@example.com"))
			.getId();
	}

}

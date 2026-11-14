package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.mangateca.api.ApiApplication;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.ProductAdmin;
import com.mangateca.api.catalog.application.ProductAdminService;
import com.mangateca.api.catalog.application.ProductCommand;
import com.mangateca.api.catalog.domain.Money;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.support.CatalogTestData;

/**
 * Feature 016 FR-026: una publicacion pendiente se republica al reiniciar. Necesita dos arranques sobre la misma
 * base de datos, asi que no usa {@code @SpringBootTest}.
 */
class EventRepublicationIT {

	/**
	 * Boot para el contenedor de un bean {@code @ServiceConnection} al cerrar el contexto, y un contenedor parado
	 * arranca uno nuevo (vacio) en el segundo arranque. Este {@code stop()} no hace nada; el real es
	 * {@link #shutdown()}, en {@code @AfterAll}.
	 */
	private static final class SharedPostgres extends PostgreSQLContainer {

		SharedPostgres() {
			super(TestcontainersConfiguration.POSTGRES_IMAGE);
		}

		@Override
		public void stop() {
			// lo para @AfterAll
		}

		void shutdown() {
			super.stop();
		}

	}

	private static final SharedPostgres POSTGRES = new SharedPostgres();

	@BeforeAll
	static void startDatabase() {
		POSTGRES.start();
	}

	@AfterAll
	static void stopDatabase() {
		POSTGRES.shutdown();
	}

	/** La conexion llega por {@code @ServiceConnection}; {@link SharedPostgres} impide que cerrar un contexto pare el contenedor. */
	@TestConfiguration(proxyBeanMethods = false)
	static class SharedDatabase {

		@Bean(destroyMethod = "")
		@ServiceConnection
		PostgreSQLContainer postgresContainer() {
			return POSTGRES;
		}

	}

	private static ConfigurableApplicationContext start() {
		return new SpringApplicationBuilder(ApiApplication.class, SharedDatabase.class, FailingProductListener.class)
			.profiles("test")
			.properties("server.port=0")
			.run();
	}

	@Test
	@DisplayName("US4-5 / FR-026: una publicación pendiente se republica al reiniciar y deja de estar pendiente")
	void shouldRepublishPendingEventsOnRestart() throws Exception {
		UUID productId;
		FailingProductListener.ACTIVE.set(true);
		try (ConfigurableApplicationContext first = start()) {
			productId = createProduct(first);
			JdbcTemplate jdbc = first.getBean(JdbcTemplate.class);
			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(pending(jdbc)).isEqualTo(1));
		}
		finally {
			SecurityContextHolder.clearContext();
			// La bandera es estatica: si el primer contexto falla, no debe quedar activa para otras clases.
			FailingProductListener.ACTIVE.set(false);
		}

		try (ConfigurableApplicationContext second = start()) {
			JdbcTemplate jdbc = second.getBean(JdbcTemplate.class);
			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(pending(jdbc)).isZero());
			// El oyente real de inventario tambien pudo quedar pendiente al cerrar el primer contexto.
			await().atMost(Duration.ofSeconds(10))
				.untilAsserted(() -> assertThat(jdbc.queryForObject(
						"SELECT count(*) FROM stock_levels WHERE product_id = ?", Integer.class, productId))
					.isEqualTo(1));
			// T034: con todo republicado, refresh() deja la gauge de pendientes en 0.
			EventPublicationMetrics metrics = second.getBean(EventPublicationMetrics.class);
			MeterRegistry registry = second.getBean(MeterRegistry.class);
			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				metrics.refresh();
				assertThat(registry.get("mangateca.events.pending").gauge().value()).isZero();
			});
		}
	}

	private static int pending(JdbcTemplate jdbc) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM event_publication WHERE completion_date IS NULL "
				+ "AND listener_id LIKE '%FailingProductListener%'", Integer.class);
		return (count == null) ? 0 : count;
	}

	private static UUID createProduct(ConfigurableApplicationContext context) {
		CatalogTestData data = new CatalogTestData(
				context.getBean(org.springframework.jdbc.core.simple.JdbcClient.class));
		String suffix = UUID.randomUUID().toString();
		UUID publisher = data.publisher("Editorial " + suffix);
		UUID author = data.author("Autor " + suffix);
		UUID genre = data.genre("Genero " + suffix);
		ProductCommand command = new ProductCommand(ProductType.MANGA, "Producto " + suffix, "Sinopsis",
				Set.of(author), publisher, Set.of(genre), null, "es", 192, LocalDate.of(2024, 1, 15),
				Money.clp(9990), "https://covers.example/cover.jpg", null, null);
		SecurityContextHolder.getContext()
			.setAuthentication(new TestingAuthenticationToken("admin", "x", "ROLE_ADMIN"));
		return context.getBean(ProductAdminService.class).create(command, new ProductAdmin(UUID.randomUUID(), "admin@example.com")).getId();
	}

}

package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.TestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Verifica V39 sobre una base nueva migrada hasta V38 con colecciones que comparten posición y tienen huecos, y luego
 * hasta V39: se renumeran 1..n sin cambiar el orden público (position, slug) y la posición pasa a ser única.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CollectionPositionMigrationIT {

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	@BeforeAll
	void migrateFreshDatabaseThroughV39() {
		this.contextJdbc.execute("CREATE DATABASE collection_position_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				this.container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/collection_position_migration$1"),
				this.container.getUsername(), this.container.getPassword());
		this.jdbc = new JdbcTemplate(dataSource);

		// Sin el bloqueo transaccional de Flyway: V28+ crean índices CONCURRENTLY, que no pueden esperar dentro de él.
		Flyway.configure()
			.dataSource(dataSource)
			.target("38")
			.configuration(Map.of("flyway.postgresql.transactional.lock", "false"))
			.load()
			.migrate();

		// Orden público antes de V39: (position, slug) → alfa(5), beta(5), gamma(5), delta(9), epsilon(30)
		insert("gamma", 5);
		insert("alfa", 5);
		insert("epsilon", 30);
		insert("beta", 5);
		insert("delta", 9);

		Flyway.configure()
			.dataSource(dataSource)
			.configuration(Map.of("flyway.postgresql.transactional.lock", "false"))
			.load()
			.migrate();
	}

	@Test
	@DisplayName("V39 está aplicada con éxito en flyway_schema_history")
	void migrationIsApplied() {
		Boolean success = this.contextJdbc
			.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '39'", Boolean.class);

		assertThat(success).isTrue();
	}

	@Test
	@DisplayName("las colecciones existentes se renumeran 1..n conservando el orden (position, slug)")
	void renumbersKeepingThePublicOrder() {
		List<Map<String, Object>> rows = this.jdbc.queryForList("SELECT slug, position FROM collections ORDER BY position");

		assertThat(rows).extracting(row -> row.get("slug"))
			.containsExactly("alfa", "beta", "gamma", "delta", "epsilon");
		assertThat(rows).extracting(row -> row.get("position")).containsExactly(1, 2, 3, 4, 5);
	}

	@Test
	@DisplayName("la posición es única y la restricción es diferible: un desplazamiento en bloque no choca consigo mismo")
	void positionIsUniqueButAShiftInOneStatementIsAllowed() {
		assertThatThrownBy(() -> insert("duplicada", 3)).isInstanceOf(DataIntegrityViolationException.class);

		this.jdbc.update("UPDATE collections SET position = position + 1 WHERE position >= 2");

		assertThat(this.jdbc.queryForList("SELECT position FROM collections ORDER BY position", Integer.class))
			.containsExactly(1, 3, 4, 5, 6);
		Map<String, Object> constraint = this.jdbc.queryForMap(
				"SELECT condeferrable, condeferred FROM pg_constraint WHERE conname = 'collections_position_uk'");
		assertThat(constraint).containsEntry("condeferrable", true).containsEntry("condeferred", false);
	}

	private void insert(String slug, int position) {
		this.jdbc.update("""
				INSERT INTO collections (id, slug, title, position, status, created_at, updated_at, version)
				VALUES (?, ?, ?, ?, 'DRAFT', now(), now(), 0)""", UUID.randomUUID(), slug, slug, position);
	}

}

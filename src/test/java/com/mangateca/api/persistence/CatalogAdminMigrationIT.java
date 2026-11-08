package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.mangateca.api.TestcontainersConfiguration;

/**
 * Verifica la conversion de datos de V4 sobre una base nueva migrada primero a V3 (la base por defecto del contexto ya
 * esta en V4 y no se toca).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CatalogAdminMigrationIT {

	private static final Instant T1 = Instant.parse("2026-01-10T10:00:00Z");

	private static final Instant T2 = Instant.parse("2026-02-20T15:30:00Z");

	private static final UUID PUBLISHED_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

	private static final UUID UNPUBLISHED_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a2");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	@BeforeAll
	void migrateFreshDatabaseThroughV3ThenV4() {
		contextJdbc.execute("CREATE DATABASE catalog_admin_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/catalog_admin_migration$1"),
				container.getUsername(), container.getPassword());
		jdbc = new JdbcTemplate(dataSource);

		Flyway.configure().dataSource(dataSource).target("3").load().migrate();
		seedV3Data();
		Flyway.configure().dataSource(dataSource).target("4").load().migrate();
	}

	private void seedV3Data() {
		UUID publisherId = UUID.randomUUID();
		UUID genreId = UUID.randomUUID();
		UUID authorId = UUID.randomUUID();
		jdbc.update("INSERT INTO publishers (id, name) VALUES (?, 'Editorial')", publisherId);
		jdbc.update("INSERT INTO genres (id, name) VALUES (?, 'Acción')", genreId);
		jdbc.update("INSERT INTO authors (id, name) VALUES (?, 'Autor')", authorId);
		insertProduct(PUBLISHED_ID, "PUBLISHED", "Publicado", publisherId, T1);
		insertProduct(UNPUBLISHED_ID, "UNPUBLISHED", "Despublicado", publisherId, T2);
		for (UUID productId : List.of(PUBLISHED_ID, UNPUBLISHED_ID)) {
			jdbc.update("INSERT INTO product_authors (product_id, author_id) VALUES (?, ?)", productId, authorId);
			jdbc.update("INSERT INTO product_genres (product_id, genre_id) VALUES (?, ?)", productId, genreId);
		}
	}

	private void insertProduct(UUID id, String status, String title, UUID publisherId, Instant createdAt) {
		jdbc.update("""
				INSERT INTO products (id, type, status, title, synopsis, price, language, page_count,
				  publication_date, cover_url, publisher_id, created_at)
				VALUES (?, 'MANGA', ?, ?, 'Sinopsis', 10000, 'es', 100, DATE '2020-01-01',
				  'https://example.com/cover.jpg', ?, ?)
				""", id, status, title, publisherId, OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
	}

	private Map<String, Object> product(UUID id) {
		return jdbc.queryForMap("""
				SELECT status, first_published_at, created_at, updated_at, version FROM products WHERE id = ?
				""", id);
	}

	private static Instant instant(Object timestamptz) {
		return ((java.sql.Timestamp) timestamptz).toInstant();
	}

	@Test
	@DisplayName("FR-014 / FR-015 / Assumptions: UNPUBLISHED pasa a DRAFT sin primera publicacion")
	void shouldConvertUnpublishedToDraftWithoutFirstPublishedAt() {
		Map<String, Object> row = product(UNPUBLISHED_ID);

		assertThat(row.get("status")).isEqualTo("DRAFT");
		assertThat(row.get("first_published_at")).isNull();
	}

	@Test
	@DisplayName("FR-015 / Assumptions: PUBLISHED conserva estado y toma created_at como primera publicacion")
	void shouldKeepPublishedWithFirstPublishedAtEqualToCreatedAt() {
		Map<String, Object> row = product(PUBLISHED_ID);

		assertThat(row.get("status")).isEqualTo("PUBLISHED");
		assertThat(instant(row.get("first_published_at"))).isEqualTo(T1);
	}

	@Test
	@DisplayName("FR-011 / FR-013: updated_at igual a created_at y version 0 en ambos productos")
	void shouldInitializeUpdatedAtAndVersion() {
		for (UUID id : List.of(PUBLISHED_ID, UNPUBLISHED_ID)) {
			Map<String, Object> row = product(id);

			assertThat(instant(row.get("updated_at"))).isEqualTo(instant(row.get("created_at")));
			assertThat(((Number) row.get("version")).longValue()).isZero();
		}
	}

	@Test
	@DisplayName("FR-014 / FR-015: CHECK de estado y de primera publicacion renombrados, el antiguo desaparece")
	void shouldReplaceStatusCheckConstraints() {
		List<String> constraints = jdbc.queryForList(
				"SELECT conname FROM pg_constraint WHERE conrelid = 'products'::regclass", String.class);

		assertThat(constraints).contains("products_status_ck", "products_first_published_ck")
			.doesNotContain("products_status_check");
	}

	@Test
	@DisplayName("FR-003 / FR-013: indices de publicacion y unicidad normalizada")
	void shouldReplaceIndexesAndAddNormalizedUniqueness() {
		List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
				String.class);

		assertThat(indexes).doesNotContain("products_pub_created_idx")
			.contains("products_pub_first_published_idx", "genres_name_normalized_uk",
					"publishers_name_normalized_uk", "series_name_normalized_uk");
	}

	@Test
	@DisplayName("FR-015: un DRAFT con first_published_at no nulo viola products_first_published_ck")
	void shouldRejectDraftWithFirstPublishedAt() {
		assertThatThrownBy(() -> jdbc.update("UPDATE products SET first_published_at = ? WHERE id = ?",
				OffsetDateTime.ofInstant(T2, ZoneOffset.UTC), UNPUBLISHED_ID))
			.hasMessageContaining("products_first_published_ck");
	}

	@Test
	@DisplayName("FR-003: genero 'accion' tras 'Acción' viola genres_name_normalized_uk")
	void shouldRejectGenreDifferingOnlyByAccentsAndCase() {
		assertThatThrownBy(
				() -> jdbc.update("INSERT INTO genres (id, name) VALUES (?, 'accion')", UUID.randomUUID()))
			.hasMessageContaining("genres_name_normalized_uk");
	}

}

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
 * Verifica V5 sobre una base nueva migrada primero a V4 con productos existentes (la base por defecto del contexto
 * no se toca).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryMigrationIT {

	private static final Instant T1 = Instant.parse("2026-01-10T10:00:00Z");

	private static final Instant T2 = Instant.parse("2026-02-20T15:30:00Z");

	private static final UUID DRAFT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

	private static final UUID PUBLISHED_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

	private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	private UUID publisherId;

	private long movementsAfterMigration;

	@BeforeAll
	void migrateFreshDatabaseThroughV4ThenV5() {
		contextJdbc.execute("CREATE DATABASE inventory_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/inventory_migration$1"),
				container.getUsername(), container.getPassword());
		jdbc = new JdbcTemplate(dataSource);

		Flyway.configure().dataSource(dataSource).target("4").load().migrate();
		seedV4Data();
		Flyway.configure().dataSource(dataSource).target("5").load().migrate();
		movementsAfterMigration = jdbc.queryForObject("SELECT count(*) FROM stock_movements", Long.class);
	}

	private void seedV4Data() {
		publisherId = UUID.randomUUID();
		UUID genreId = UUID.randomUUID();
		UUID authorId = UUID.randomUUID();
		jdbc.update("INSERT INTO publishers (id, name) VALUES (?, 'Editorial')", publisherId);
		jdbc.update("INSERT INTO genres (id, name) VALUES (?, 'Acción')", genreId);
		jdbc.update("INSERT INTO authors (id, name) VALUES (?, 'Autor')", authorId);
		insertProduct(DRAFT_ID, "DRAFT", "Borrador", publisherId, T1, null);
		insertProduct(PUBLISHED_ID, "PUBLISHED", "Publicado", publisherId, T2, T2);
		for (UUID productId : List.of(DRAFT_ID, PUBLISHED_ID)) {
			jdbc.update("INSERT INTO product_authors (product_id, author_id) VALUES (?, ?)", productId, authorId);
			jdbc.update("INSERT INTO product_genres (product_id, genre_id) VALUES (?, ?)", productId, genreId);
		}
	}

	private void insertProduct(UUID id, String status, String title, UUID publisherId, Instant createdAt,
			Instant firstPublishedAt) {
		jdbc.update("""
				INSERT INTO products (id, type, status, title, synopsis, price, language, page_count,
				  publication_date, cover_url, publisher_id, created_at, updated_at, first_published_at)
				VALUES (?, 'MANGA', ?, ?, 'Sinopsis', 10000, 'es', 100, DATE '2020-01-01',
				  'https://example.com/cover.jpg', ?, ?, ?, ?)
				""", id, status, title, publisherId, utc(createdAt), utc(createdAt),
				firstPublishedAt == null ? null : utc(firstPublishedAt));
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static Instant instant(Object timestamptz) {
		return ((java.sql.Timestamp) timestamptz).toInstant();
	}

	private void insertMovement(UUID productId, int delta, String reason, long stockVersion) {
		jdbc.update("""
				INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id,
				  admin_email, stock_version, created_at)
				VALUES (?, ?, ?, 0, ?, NULL, ?, 'admin@example.com', ?, ?)
				""", UUID.randomUUID(), productId, delta, reason, ADMIN_ID, stockVersion, utc(T2));
	}

	@Test
	@DisplayName("FR-001 / FR-002 / Edge Cases: una fila por producto existente con 0, version 0 y updated_at = created_at")
	void shouldBackfillOneStockLevelPerProduct() {
		Map<UUID, Instant> createdAt = Map.of(DRAFT_ID, T1, PUBLISHED_ID, T2);
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM stock_levels WHERE product_id IN (?, ?)",
				DRAFT_ID, PUBLISHED_ID);

		assertThat(rows).hasSize(2);
		for (Map<String, Object> row : rows) {
			UUID productId = (UUID) row.get("product_id");
			assertThat(createdAt).containsKey(productId);
			assertThat(((Number) row.get("quantity")).intValue()).isZero();
			assertThat(((Number) row.get("version")).longValue()).isZero();
			assertThat(instant(row.get("updated_at"))).isEqualTo(createdAt.get(productId));
		}
	}

	@Test
	@DisplayName("Assumptions: los productos existentes no reciben movimientos")
	void shouldNotCreateMovements() {
		assertThat(movementsAfterMigration).isZero();
	}

	@Test
	@DisplayName("data-model §1: restricciones con nombre de stock_levels y stock_movements")
	void shouldCreateNamedConstraints() {
		List<String> constraints = jdbc.queryForList("""
				SELECT conname FROM pg_constraint
				WHERE conrelid IN ('stock_levels'::regclass, 'stock_movements'::regclass)
				""", String.class);

		assertThat(constraints).contains("stock_levels_product_id_fkey", "stock_levels_quantity_ck",
				"stock_movements_product_id_fkey", "stock_movements_delta_ck", "stock_movements_quantity_after_ck",
				"stock_movements_reason_ck", "stock_movements_stock_version_ck",
				"stock_movements_product_version_uk");
	}

	@Test
	@DisplayName("data-model §3: indice del listado por cantidad")
	void shouldCreateQuantityIndex() {
		List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
				String.class);

		assertThat(indexes).contains("stock_levels_quantity_idx");
	}

	@Test
	@DisplayName("FR-001: una cantidad negativa viola stock_levels_quantity_ck")
	void shouldRejectNegativeQuantity() {
		assertThatThrownBy(() -> jdbc.update("UPDATE stock_levels SET quantity = -1 WHERE product_id = ?", DRAFT_ID))
			.hasMessageContaining("stock_levels_quantity_ck");
	}

	@Test
	@DisplayName("FR-004: delta 0 o fuera de ±100 000 viola stock_movements_delta_ck")
	void shouldRejectInvalidDelta() {
		for (int delta : new int[] { 0, 100_001, -100_001 }) {
			assertThatThrownBy(() -> insertMovement(DRAFT_ID, delta, "CORRECTION", 1))
				.hasMessageContaining("stock_movements_delta_ck");
		}
	}

	@Test
	@DisplayName("FR-005: un motivo desconocido viola stock_movements_reason_ck")
	void shouldRejectUnknownReason() {
		assertThatThrownBy(() -> insertMovement(DRAFT_ID, 1, "FOO", 1))
			.hasMessageContaining("stock_movements_reason_ck");
	}

	@Test
	@DisplayName("R7: stock_version 0 viola stock_movements_stock_version_ck")
	void shouldRejectZeroStockVersion() {
		assertThatThrownBy(() -> insertMovement(DRAFT_ID, 1, "RESTOCK", 0))
			.hasMessageContaining("stock_movements_stock_version_ck");
	}

	@Test
	@DisplayName("R7: dos movimientos con la misma version del mismo producto violan stock_movements_product_version_uk")
	void shouldRejectDuplicatedStockVersion() {
		insertMovement(PUBLISHED_ID, 5, "RESTOCK", 1);

		assertThatThrownBy(() -> insertMovement(PUBLISHED_ID, 3, "RESTOCK", 1))
			.hasMessageContaining("stock_movements_product_version_uk");
	}

	@Test
	@DisplayName("FR-012: eliminar un borrador borra su stock y sus movimientos en cascada")
	void shouldCascadeDraftDeletion() {
		UUID draftId = UUID.randomUUID();
		insertProduct(draftId, "DRAFT", "Borrador a eliminar", publisherId, T1, null);
		jdbc.update("INSERT INTO stock_levels (product_id, quantity, version, updated_at) VALUES (?, 2, 1, ?)",
				draftId, utc(T2));
		insertMovement(draftId, 2, "RESTOCK", 1);

		jdbc.update("DELETE FROM products WHERE id = ?", draftId);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_levels WHERE product_id = ?", Long.class,
				draftId))
			.isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_movements WHERE product_id = ?", Long.class,
				draftId))
			.isZero();
	}

}

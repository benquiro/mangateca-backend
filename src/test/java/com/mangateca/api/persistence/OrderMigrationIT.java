package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
 * Verifica V7 sobre una base nueva migrada hasta V6 con datos previos y luego hasta V7, y V8 sobre esa misma base
 * con un historial previo (la base por defecto del contexto no se toca).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderMigrationIT {

	private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	private UUID productId;

	private UUID previousMovementId;

	private UUID previousStatusChangeId;

	@BeforeAll
	void migrateFreshDatabaseThroughV7() {
		contextJdbc.execute("CREATE DATABASE order_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/order_migration$1"), container.getUsername(),
				container.getPassword());
		jdbc = new JdbcTemplate(dataSource);

		Flyway.configure().dataSource(dataSource).target("6").load().migrate();
		UUID publisherId = UUID.randomUUID();
		jdbc.update("INSERT INTO publishers (id, name) VALUES (?, 'Editorial')", publisherId);
		productId = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO products (id, type, status, title, synopsis, price, language, page_count,
				  publication_date, cover_url, publisher_id, created_at, updated_at, first_published_at)
				VALUES (?, 'MANGA', 'PUBLISHED', 'Producto', 'Sinopsis', 1050, 'es', 100, DATE '2020-01-01',
				  'https://example.com/cover.jpg', ?, ?, ?, ?)
				""", productId, publisherId, utc(NOW), utc(NOW), utc(NOW));
		jdbc.update("INSERT INTO stock_levels (product_id, quantity, version, updated_at) VALUES (?, 5, 1, ?)",
				productId, utc(NOW));
		previousMovementId = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id,
				  admin_email, stock_version, created_at)
				VALUES (?, ?, 5, 5, 'RESTOCK', NULL, ?, 'admin@example.com', 1, ?)
				""", previousMovementId, productId, UUID.randomUUID(), utc(NOW));

		Flyway.configure().dataSource(dataSource).target("7").load().migrate();
		UUID previousOrderId = insertOrder("PENDING_PAYMENT", null);
		previousStatusChangeId = insertStatusChange(previousOrderId, 1);

		Flyway.configure()
			.dataSource(dataSource)
			.configuration(java.util.Map.of("flyway.postgresql.transactional.lock", "false"))
			.load()
			.migrate();
	}

	private UUID insertOrder(String status, String cancellationReason) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region,
				  ship_phone, created_at, payment_deadline, updated_at)
				VALUES (?, ?, 'c@example.com', ?, ?, 2100, 2, 'Ana', 'Calle 1', NULL, 'Providencia',
				  'Metropolitana', '+56911111111', ?, ?, ?)
				""", id, UUID.randomUUID(), status, cancellationReason, utc(NOW), utc(NOW.plusSeconds(1800)),
				utc(NOW));
		return id;
	}

	private void insertLine(UUID orderId, int position, UUID product, long unitPrice, int quantity, long subtotal) {
		jdbc.update("""
				INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
				VALUES (?, ?, ?, ?, 'Producto', ?, ?, ?)
				""", UUID.randomUUID(), orderId, position, product, unitPrice, quantity, subtotal);
	}

	private UUID insertStatusChange(UUID orderId, int sequence) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at)
				VALUES (?, ?, ?, 'PENDING_PAYMENT', NULL, ?)
				""", id, orderId, sequence, utc(NOW));
		return id;
	}

	private void insertCancellation(UUID orderId, int sequence, String reason, UUID adminId, String adminEmail,
			String note) {
		jdbc.update("""
				INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at,
				  admin_id, admin_email, note)
				VALUES (?, ?, ?, 'CANCELLED', ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), orderId, sequence, reason, utc(NOW), adminId, adminEmail, note);
	}

	private UUID insertAttempt(UUID orderId, String result) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, attempted_at, resolved_at)
				VALUES (?, ?, ?, 2100, ?, ?, ?)
				""", id, orderId, result, "ref-" + id, utc(NOW), "PENDING".equals(result) ? null : utc(NOW));
		return id;
	}

	private void insertRefund(UUID orderId, UUID paymentAttemptId, long amount) {
		jdbc.update("""
				INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at, reason)
				VALUES (?, ?, ?, ?, 'sim_ref', ?, 'ADMIN_CANCELLATION')
				""", UUID.randomUUID(), orderId, paymentAttemptId, amount, utc(NOW));
	}

	private void insertMovement(String reason, int delta, UUID adminId, String adminEmail, UUID orderId,
			long stockVersion) {
		jdbc.update("""
				INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id,
				  admin_email, order_id, stock_version, created_at)
				VALUES (?, ?, ?, 3, ?, NULL, ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), productId, delta, reason, adminId, adminEmail, orderId, stockVersion,
				utc(NOW));
	}

	private long count(String table, UUID orderId) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE order_id = ?", Long.class, orderId);
	}

	private UUID insertAdminCancelledOrder() {
		return insertOrder("CANCELLED", "ADMIN");
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	@Test
	@DisplayName("FR-022: el movimiento de administrador previo a V7 sigue valido con order_id nulo")
	void shouldKeepPreviousAdminMovementValid() {
		assertThat(jdbc.queryForObject("SELECT order_id IS NULL FROM stock_movements WHERE id = ?", Boolean.class,
				previousMovementId))
			.isTrue();
		assertThat(jdbc.queryForObject(
				"SELECT convalidated FROM pg_constraint WHERE conname = 'stock_movements_origin_ck'", Boolean.class))
			.isTrue();
	}

	@Test
	@DisplayName("data-model §1–§5: restricciones con nombre de orders, order_lines, order_status_changes, payment_attempts y stock_movements")
	void shouldCreateNamedConstraints() {
		List<String> constraints = jdbc.queryForList("""
				SELECT conname FROM pg_constraint
				WHERE conrelid IN ('orders'::regclass, 'order_lines'::regclass, 'order_status_changes'::regclass,
				  'payment_attempts'::regclass, 'stock_movements'::regclass)
				""", String.class);

		assertThat(constraints).contains("orders_status_ck", "orders_cancellation_reason_ck",
				"orders_cancellation_consistency_ck", "orders_total_ck", "orders_total_quantity_ck",
				"orders_payment_deadline_ck", "order_lines_order_id_fkey", "order_lines_position_ck",
				"order_lines_unit_price_ck", "order_lines_quantity_ck", "order_lines_subtotal_ck",
				"order_lines_order_position_uk", "order_lines_order_product_uk", "order_status_changes_order_id_fkey",
				"order_status_changes_status_ck", "order_status_changes_cancellation_reason_ck",
				"order_status_changes_cancellation_consistency_ck", "order_status_changes_order_sequence_uk",
				"payment_attempts_order_id_fkey", "payment_attempts_result_ck", "payment_attempts_amount_ck",
				"stock_movements_reason_ck", "stock_movements_origin_ck");
	}

	@Test
	@DisplayName("R7 / R12: indices de listados, expiracion e intentos de pago")
	void shouldCreateIndexes() {
		List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
				String.class);

		assertThat(indexes).contains("orders_customer_created_idx", "orders_status_created_idx",
				"orders_created_idx", "orders_pending_deadline_idx", "payment_attempts_order_idx",
				"payment_attempts_one_approved_uk");
	}

	@Test
	@DisplayName("FR-016: CANCELLED sin motivo o PAID con motivo violan orders_cancellation_consistency_ck")
	void shouldRejectIncoherentCancellationReason() {
		assertThatThrownBy(() -> insertOrder("CANCELLED", null))
			.hasMessageContaining("orders_cancellation_consistency_ck");
		assertThatThrownBy(() -> insertOrder("PAID", "CUSTOMER"))
			.hasMessageContaining("orders_cancellation_consistency_ck");
	}

	@Test
	@DisplayName("FR-003: subtotal distinto de unit_price * quantity o cantidad 11 violan sus CHECK")
	void shouldRejectInvalidLines() {
		UUID orderId = insertOrder("PENDING_PAYMENT", null);

		assertThatThrownBy(() -> insertLine(orderId, 1, productId, 1050, 2, 2000))
			.hasMessageContaining("order_lines_subtotal_ck");
		assertThatThrownBy(() -> insertLine(orderId, 1, productId, 1050, 11, 11550))
			.hasMessageContaining("order_lines_quantity_ck");
	}

	@Test
	@DisplayName("FR-011: dos intentos APPROVED de la misma orden violan payment_attempts_one_approved_uk")
	void shouldRejectSecondApprovedAttempt() {
		UUID orderId = insertOrder("PAID", null);
		insertAttempt(orderId, "DECLINED");
		insertAttempt(orderId, "APPROVED");

		assertThatThrownBy(() -> insertAttempt(orderId, "APPROVED"))
			.hasMessageContaining("payment_attempts_one_approved_uk");
	}

	@Test
	@DisplayName("FR-022: un movimiento ORDER exige orden y no admite administrador; RESTOCK lo contrario")
	void shouldEnforceMovementOrigin() {
		UUID orderId = UUID.randomUUID();
		UUID adminId = UUID.randomUUID();

		assertThatThrownBy(() -> insertMovement("ORDER", -2, adminId, "admin@example.com", orderId, 2))
			.hasMessageContaining("stock_movements_origin_ck");
		assertThatThrownBy(() -> insertMovement("ORDER", -2, null, null, null, 2))
			.hasMessageContaining("stock_movements_origin_ck");
		assertThatThrownBy(() -> insertMovement("RESTOCK", 2, adminId, "admin@example.com", orderId, 2))
			.hasMessageContaining("stock_movements_origin_ck");
		assertThatThrownBy(() -> insertMovement("RESTOCK", 2, null, null, null, 2))
			.hasMessageContaining("stock_movements_origin_ck");
	}

	@Test
	@DisplayName("FR-022: un movimiento ORDER con delta -2, orden y sin administrador se inserta")
	void shouldAcceptOrderMovement() {
		assertThatCode(() -> insertMovement("ORDER", -2, null, null, UUID.randomUUID(), 3))
			.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("R12: borrar una orden borra sus lineas, cambios de estado e intentos en cascada")
	void shouldCascadeOrderDeletion() {
		UUID orderId = insertOrder("PENDING_PAYMENT", null);
		insertLine(orderId, 1, productId, 1050, 2, 2100);
		insertStatusChange(orderId, 1);
		insertAttempt(orderId, "DECLINED");

		jdbc.update("DELETE FROM orders WHERE id = ?", orderId);

		assertThat(count("order_lines", orderId)).isZero();
		assertThat(count("order_status_changes", orderId)).isZero();
		assertThat(count("payment_attempts", orderId)).isZero();
	}

	// --- V8 (feature 008) ---

	@Test
	@DisplayName("008 FR-014: las filas previas de order_status_changes quedan con admin_id, admin_email y note en NULL")
	void shouldKeepPreviousStatusChangesWithoutAuthor() {
		assertThat(jdbc.queryForObject(
				"SELECT admin_id IS NULL AND admin_email IS NULL AND note IS NULL FROM order_status_changes WHERE id = ?",
				Boolean.class, previousStatusChangeId))
			.isTrue();
	}

	@Test
	@DisplayName("008 data-model §7: columnas nuevas de order_status_changes con su tipo y nulas")
	void shouldAddAuthorAndNoteColumns() {
		List<String> columns = jdbc.queryForList("""
				SELECT column_name || ':' || data_type || ':' || coalesce(character_maximum_length::text, '-') || ':'
				  || is_nullable
				FROM information_schema.columns
				WHERE table_name = 'order_status_changes' AND column_name IN ('admin_id', 'admin_email', 'note')
				""", String.class);

		assertThat(columns).containsExactlyInAnyOrder("admin_id:uuid:-:YES",
				"admin_email:character varying:254:YES", "note:character varying:500:YES");
	}

	@Test
	@DisplayName("008 data-model §7: los CHECK de motivo aceptan ADMIN y siguen rechazando un valor desconocido")
	void shouldAcceptAdminCancellationReason() {
		UUID orderId = insertAdminCancelledOrder();
		UUID adminId = UUID.randomUUID();

		assertThatCode(() -> insertCancellation(orderId, 1, "ADMIN", adminId, "admin@example.com", "Fraude"))
			.doesNotThrowAnyException();
		assertThatThrownBy(() -> insertOrder("CANCELLED", "FOO")).hasMessageContaining("orders_cancellation_reason_ck");
		assertThatThrownBy(() -> insertCancellation(orderId, 2, "FOO", adminId, "admin@example.com", "Fraude"))
			.hasMessageContaining("order_status_changes_cancellation_reason_ck");
	}

	@Test
	@DisplayName("008 data-model §7: admin_id y admin_email van juntos (order_status_changes_admin_ck)")
	void shouldRequireAdminIdAndEmailTogether() {
		UUID orderId = insertAdminCancelledOrder();

		assertThatThrownBy(() -> insertCancellation(orderId, 1, "ADMIN", UUID.randomUUID(), null, null))
			.hasMessageContaining("order_status_changes_admin_ck");
		assertThatThrownBy(() -> insertCancellation(orderId, 1, "ADMIN", null, "admin@example.com", null))
			.hasMessageContaining("order_status_changes_admin_ck");
	}

	@Test
	@DisplayName("008 FR-003: nota sin administrador o vacía viola order_status_changes_note_ck; 501 caracteres excede VARCHAR(500)")
	void shouldRejectInvalidNotes() {
		UUID orderId = insertAdminCancelledOrder();
		UUID adminId = UUID.randomUUID();

		assertThatThrownBy(() -> insertCancellation(orderId, 1, "ADMIN", null, null, "Fraude"))
			.hasMessageContaining("order_status_changes_note_ck");
		assertThatThrownBy(() -> insertCancellation(orderId, 1, "ADMIN", adminId, "admin@example.com", ""))
			.hasMessageContaining("order_status_changes_note_ck");
		assertThatThrownBy(
				() -> insertCancellation(orderId, 1, "ADMIN", adminId, "admin@example.com", "x".repeat(501)))
			.hasMessageContaining("character varying(500)");
		assertThatCode(() -> insertCancellation(orderId, 1, "ADMIN", adminId, "admin@example.com", "x".repeat(500)))
			.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("008 FR-005: un segundo reembolso de la misma orden o del mismo intento y un monto 0 se rechazan")
	void shouldRejectInvalidRefunds() {
		UUID orderId = insertAdminCancelledOrder();
		UUID approved = insertAttempt(orderId, "APPROVED");
		UUID declined = insertAttempt(orderId, "DECLINED");
		UUID otherOrderId = insertAdminCancelledOrder();

		assertThatThrownBy(() -> insertRefund(orderId, approved, 0)).hasMessageContaining("refunds_amount_ck");
		insertRefund(orderId, approved, 2100);
		assertThatThrownBy(() -> insertRefund(orderId, declined, 2100)).hasMessageContaining("refunds_order_uk");
		assertThatThrownBy(() -> insertRefund(otherOrderId, approved, 2100))
			.hasMessageContaining("refunds_payment_attempt_uk");
		assertThatThrownBy(() -> insertRefund(otherOrderId, UUID.randomUUID(), 2100))
			.hasMessageContaining("refunds_payment_attempt_id_fkey");
	}

	@Test
	@DisplayName("008 data-model §7: borrar una orden borra su reembolso en cascada")
	void shouldCascadeRefundDeletion() {
		UUID orderId = insertAdminCancelledOrder();
		insertRefund(orderId, insertAttempt(orderId, "APPROVED"), 2100);

		jdbc.update("DELETE FROM orders WHERE id = ?", orderId);

		assertThat(count("refunds", orderId)).isZero();
	}

}

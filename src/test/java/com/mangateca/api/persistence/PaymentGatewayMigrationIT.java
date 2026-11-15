package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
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
 * Verifica V18 sobre una base nueva migrada hasta V17 con datos previos y luego hasta V18:
 * rellenos de {@code resolved_at} y {@code refunds.reason}, CHECKs e índices únicos (data-model §1, §3–§5).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentGatewayMigrationIT {

	private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	private UUID previousAttemptId;

	private UUID previousRefundId;

	@BeforeAll
	void migrateFreshDatabaseThroughV18() {
		contextJdbc.execute("CREATE DATABASE payment_gateway_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/payment_gateway_migration$1"),
				container.getUsername(),
				container.getPassword());
		jdbc = new JdbcTemplate(dataSource);

		Flyway.configure().dataSource(dataSource).target("17").load().migrate();

		UUID previousOrderId = insertOrder("CANCELLED", "ADMIN");
		previousAttemptId = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, attempted_at)
				VALUES (?, ?, 'APPROVED', 2100, 'sim_prev_1', ?)
				""", previousAttemptId, previousOrderId, Timestamp.from(NOW));
		previousRefundId = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at)
				VALUES (?, ?, ?, 2100, 'ref_prev_1', ?)
				""", previousRefundId, previousOrderId, previousAttemptId, Timestamp.from(NOW.plusSeconds(60)));

		Flyway.configure()
			.dataSource(dataSource)
			.configuration(java.util.Map.of("flyway.postgresql.transactional.lock", "false"))
			.load()
			.migrate();
	}

	@Test
	@DisplayName("V18 está aplicada con éxito en flyway_schema_history")
	void migrationIsApplied() {
		Boolean success = contextJdbc.queryForObject(
				"SELECT success FROM flyway_schema_history WHERE version = '18'", Boolean.class);

		assertThat(success).isTrue();
	}

	@Test
	@DisplayName("V18 rellena resolved_at = attempted_at en intentos previos y reason = ADMIN_CANCELLATION en reembolsos previos")
	void backfillsExistingAttemptsAndRefunds() {
		Timestamp attemptedAt = jdbc.queryForObject(
				"SELECT attempted_at FROM payment_attempts WHERE id = ?", Timestamp.class, previousAttemptId);
		Timestamp resolvedAt = jdbc.queryForObject(
				"SELECT resolved_at FROM payment_attempts WHERE id = ?", Timestamp.class, previousAttemptId);
		String reason = jdbc.queryForObject(
				"SELECT reason FROM refunds WHERE id = ?", String.class, previousRefundId);

		assertThat(resolvedAt).isEqualTo(attemptedAt);
		assertThat(reason).isEqualTo("ADMIN_CANCELLATION");
	}

	@Test
	@DisplayName("payment_attempts acepta PENDING con resolved_at nulo y rechaza combinaciones inconsistentes")
	void enforcesPendingAndResolvedConsistency() {
		UUID orderId = insertOrder("PENDING_PAYMENT", null);
		UUID pendingId = UUID.randomUUID();

		assertThat(insertAttempt(pendingId, orderId, "PENDING", "sim_" + pendingId, null)).isEqualTo(1);

		UUID otherOrderId = insertOrder("PENDING_PAYMENT", null);
		assertThatThrownBy(() -> insertAttempt(
				UUID.randomUUID(), otherOrderId, "PENDING", "sim_bad_pending", NOW))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_attempts_resolved_consistency_ck");

		assertThatThrownBy(() -> insertAttempt(
				UUID.randomUUID(), otherOrderId, "APPROVED", "sim_bad_approved", null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_attempts_resolved_consistency_ck");

		assertThatThrownBy(() -> insertAttempt(
				UUID.randomUUID(), otherOrderId, "DECLINED", "sim_bad_declined", null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_attempts_resolved_consistency_ck");
	}

	@Test
	@DisplayName("payment_attempts rechaza un segundo intento PENDING en la misma orden y gateway_reference duplicado")
	void enforcesOnePendingPerOrderAndUniqueGatewayReference() {
		UUID orderId = insertOrder("PENDING_PAYMENT", null);
		insertAttempt(UUID.randomUUID(), orderId, "PENDING", "sim_unique_1", null);

		assertThatThrownBy(() -> insertAttempt(
				UUID.randomUUID(), orderId, "PENDING", "sim_unique_2", null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_attempts_one_pending_uk");

		UUID anotherOrderId = insertOrder("PENDING_PAYMENT", null);
		assertThatThrownBy(() -> insertAttempt(
				UUID.randomUUID(), anotherOrderId, "PENDING", "sim_unique_1", null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_attempts_gateway_reference_uk");
	}

	@Test
	@DisplayName("refunds exige reason válido y no nulo")
	void enforcesRefundReason() {
		UUID orderId = insertOrder("CANCELLED", "EXPIRED");
		UUID attemptId = UUID.randomUUID();
		insertAttempt(attemptId, orderId, "APPROVED", "sim_late_" + attemptId, NOW);

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at, reason)
				VALUES (?, ?, ?, 2100, 'ref_null', ?, NULL)
				""", UUID.randomUUID(), orderId, attemptId, Timestamp.from(NOW)))
			.isInstanceOf(DataIntegrityViolationException.class);

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at, reason)
				VALUES (?, ?, ?, 2100, 'ref_bad', ?, 'OTHER')
				""", UUID.randomUUID(), orderId, attemptId, Timestamp.from(NOW)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("refunds_reason_ck");

		assertThat(jdbc.update("""
				INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at, reason)
				VALUES (?, ?, ?, 2100, 'ref_late', ?, 'LATE_APPROVAL')
				""", UUID.randomUUID(), orderId, attemptId, Timestamp.from(NOW))).isEqualTo(1);
	}

	@Test
	@DisplayName("payment_idempotency_keys exige PK compuesta, huella de 32 bytes y respuesta solo cuando COMPLETED")
	void enforcesIdempotencyKeysConstraints() {
		UUID customerId = UUID.randomUUID();
		byte[] fp = new byte[32];

		assertThatThrownBy(() -> insertIdempotencyKey(customerId, "k-bad-fp", new byte[31], "IN_PROGRESS", null, null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_idempotency_keys_fingerprint_length_ck");

		assertThatThrownBy(() -> insertIdempotencyKey(customerId, "k-no-body", fp, "COMPLETED", 202, null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_idempotency_keys_completed_response_ck");

		assertThatThrownBy(() -> insertIdempotencyKey(customerId, "k-no-status", fp, "COMPLETED", null, "{}"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_idempotency_keys_completed_response_ck");

		assertThat(insertIdempotencyKey(customerId, "k-1", fp, "IN_PROGRESS", null, null)).isEqualTo(1);
		assertThatThrownBy(() -> insertIdempotencyKey(customerId, "k-1", fp, "IN_PROGRESS", null, null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_idempotency_keys_pk");
	}

	@Test
	@DisplayName("payment_notifications exige consistencia entre outcome UNKNOWN y payment_attempt_id")
	void enforcesPaymentNotificationsConstraints() {
		UUID orderId = insertOrder("PENDING_PAYMENT", null);
		UUID attemptId = UUID.randomUUID();
		insertAttempt(attemptId, orderId, "APPROVED", "sim_notif_" + attemptId, NOW);

		assertThatThrownBy(() -> insertNotification("req-1", "sim_unknown", attemptId, "UNKNOWN"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_notifications_unknown_attempt_ck");

		assertThatThrownBy(() -> insertNotification("req-2", "sim_applied", null, "APPLIED"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("payment_notifications_unknown_attempt_ck");

		assertThat(insertNotification("req-3", "sim_unknown", null, "UNKNOWN")).isEqualTo(1);
		assertThat(insertNotification("req-4", "sim_notif_" + attemptId, attemptId, "APPLIED")).isEqualTo(1);
	}

	@Test
	@DisplayName("H28: V27 crea índices CONCURRENTLY en payment_notifications (received_at y payment_attempt_id)")
	void createsNotificationIndexesInV27() {
		Boolean success = contextJdbc.queryForObject(
				"SELECT success FROM flyway_schema_history WHERE version = '27'", Boolean.class);
		java.util.List<String> indexes = jdbc.queryForList(
				"SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'payment_notifications'",
				String.class);

		assertThat(success).isTrue();
		assertThat(indexes).contains(
				"payment_notifications_received_at_idx",
				"payment_notifications_attempt_idx");
	}

	private UUID insertOrder(String status, String cancellationReason) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region,
				  ship_phone, created_at, payment_deadline, updated_at)
				VALUES (?, ?, 'c@example.com', ?, ?, 2100, 2, 'Ana', 'Calle 1', NULL, 'Providencia',
				  'Metropolitana', '+56911111111', ?, ?, ?)
				""", id, UUID.randomUUID(), status, cancellationReason, Timestamp.from(NOW),
				Timestamp.from(NOW.plusSeconds(1800)), Timestamp.from(NOW));
		return id;
	}

	private int insertAttempt(UUID id, UUID orderId, String result, String gatewayRef, Instant resolvedAt) {
		return jdbc.update("""
				INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference,
				  gateway_idempotency_key, attempted_at, resolved_at)
				VALUES (?, ?, ?, 2100, ?, ?, ?, ?)
				""", id, orderId, result, gatewayRef, UUID.randomUUID().toString(), Timestamp.from(NOW),
				resolvedAt == null ? null : Timestamp.from(resolvedAt));
	}

	private int insertIdempotencyKey(
			UUID customerId, String key, byte[] fingerprint, String status, Integer responseStatus, String responseBody) {
		return jdbc.update("""
				INSERT INTO payment_idempotency_keys
				  (customer_id, idempotency_key, fingerprint, status, response_status, response_body, created_at, locked_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)
				""", customerId, key, fingerprint, status, responseStatus, responseBody, Timestamp.from(NOW),
				Timestamp.from(NOW));
	}

	private int insertNotification(String requestId, String gatewayPaymentId, UUID attemptId, String outcome) {
		return jdbc.update("""
				INSERT INTO payment_notifications
				  (id, request_id, gateway_payment_id, payment_attempt_id, outcome, received_at)
				VALUES (?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), requestId, gatewayPaymentId, attemptId, outcome, Timestamp.from(NOW));
	}
}

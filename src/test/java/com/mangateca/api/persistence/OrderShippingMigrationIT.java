package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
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
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Verifica V19 sobre una base nueva migrada hasta V18 con datos previos y luego hasta V19:
 * columnas de dinero y despacho en {@code orders}, tabla {@code shipment_corrections} y CHECKs de
 * {@code admin_audit_entries} (data-model §2, §3, §5, §6).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderShippingMigrationIT {

	private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	private UUID previousOrderId;

	private UUID previousShippedOrderId;

	@BeforeAll
	void migrateFreshDatabaseThroughV19() {
		contextJdbc.execute("CREATE DATABASE order_shipping_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/order_shipping_migration$1"),
				container.getUsername(),
				container.getPassword());
		jdbc = new JdbcTemplate(dataSource);

		Flyway.configure().dataSource(dataSource).target("18").load().migrate();

		previousOrderId = insertPreV19Order("PAID", 15990);
		previousShippedOrderId = insertPreV19Order("SHIPPED", 21000);

		Flyway.configure()
			.dataSource(dataSource)
			.configuration(java.util.Map.of("flyway.postgresql.transactional.lock", "false"))
			.load()
			.migrate();
	}

	@Test
	@DisplayName("V19 está aplicada con éxito en flyway_schema_history")
	void migrationIsApplied() {
		Boolean success = contextJdbc.queryForObject(
				"SELECT success FROM flyway_schema_history WHERE version = '19'", Boolean.class);

		assertThat(success).isTrue();
	}

	@Test
	@DisplayName("orders.shipping_cost es NUMERIC(12,0) NOT NULL DEFAULT 0 y una fila previa queda con shipping_cost=0 y products_subtotal=total")
	void backfillsExistingOrdersAndDefinesGeneratedSubtotal() {
		Map<String, Object> column = jdbc.queryForMap("""
				SELECT data_type, numeric_precision, numeric_scale, is_nullable, column_default
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'orders' AND column_name = 'shipping_cost'
				""");
		assertThat(column)
			.containsEntry("data_type", "numeric")
			.containsEntry("numeric_precision", 12)
			.containsEntry("numeric_scale", 0)
			.containsEntry("is_nullable", "NO")
			.containsEntry("column_default", "0");

		Map<String, Object> row = jdbc.queryForMap(
				"SELECT total, shipping_cost, products_subtotal FROM orders WHERE id = ?", previousOrderId);
		assertThat((BigDecimal) row.get("shipping_cost")).isEqualByComparingTo("0");
		assertThat((BigDecimal) row.get("products_subtotal")).isEqualByComparingTo((BigDecimal) row.get("total"));

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO orders (id, customer_id, customer_email, status, total, shipping_cost, products_subtotal,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region,
				  ship_phone, created_at, payment_deadline, updated_at)
				VALUES (?, ?, 'c@example.com', 'PENDING_PAYMENT', 10000, 3990, 6010, 1, 'Ana', 'Calle 1', NULL,
				  'Providencia', 'Metropolitana', '+56911111111', ?, ?, ?)
				""", UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(NOW),
				Timestamp.from(NOW.plusSeconds(1800)), Timestamp.from(NOW)))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("products_subtotal");

		assertThatThrownBy(() -> jdbc.update(
				"UPDATE orders SET products_subtotal = 1 WHERE id = ?", previousOrderId))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("products_subtotal");
	}

	@Test
	@DisplayName("CHECK de shipping_cost rechaza negativo y shipping_cost = total")
	void enforcesShippingCostBounds() {
		assertThatThrownBy(() -> insertOrder("PENDING_PAYMENT", 10000, -1, null, null, null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipping_cost_ck");

		assertThatThrownBy(() -> insertOrder("PENDING_PAYMENT", 3990, 3990, null, null, null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipping_cost_ck");

		UUID okId = insertOrder("PENDING_PAYMENT", 13990, 3990, null, null, null);
		BigDecimal subtotal = jdbc.queryForObject(
				"SELECT products_subtotal FROM orders WHERE id = ?", BigDecimal.class, okId);
		assertThat(subtotal).isEqualByComparingTo("10000");
	}

	@Test
	@DisplayName("orders_shipment_ck rechaza despacho parcial, en PAID, carrier inválido y guía inválida, y acepta tres nulas en SHIPPED")
	void enforcesShipmentConsistency() {
		assertThat(previousShippedOrderId).isNotNull();

		// Despacho parcial (1 o 2 de las 3 columnas)
		assertThatThrownBy(() -> insertOrder("SHIPPED", 13990, 3990, "CHILEXPRESS", null, null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipment_ck");
		assertThatThrownBy(() -> insertOrder("SHIPPED", 13990, 3990, "CHILEXPRESS", "99123456789", null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipment_ck");

		// Despacho en PAID
		assertThatThrownBy(() -> insertOrder("PAID", 13990, 3990, "CHILEXPRESS", "99123456789", NOW))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipment_ck");

		// Carrier fuera de la lista
		assertThatThrownBy(() -> insertOrder("SHIPPED", 13990, 3990, "DHL", "99123456789", NOW))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipment_ck");

		// Guías inválidas
		assertThatThrownBy(() -> insertOrder("SHIPPED", 13990, 3990, "CHILEXPRESS", "ab", NOW))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipment_ck");
		assertThatThrownBy(() -> insertOrder("SHIPPED", 13990, 3990, "CHILEXPRESS", "a b c d", NOW))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("orders_shipment_ck");

		// Válido con las tres nulas en SHIPPED y válido con las tres presentes
		assertThat(insertOrder("SHIPPED", 13990, 3990, null, null, null)).isNotNull();
		assertThat(insertOrder("SHIPPED", 13990, 3990, "STARKEN", "AB-1234", NOW)).isNotNull();
	}

	@Test
	@DisplayName("shipment_corrections exige UNIQUE(order_id, sequence), anterior consistente y distinto al nuevo")
	void enforcesShipmentCorrectionsConstraints() {
		UUID orderId = insertOrder("SHIPPED", 13990, 3990, "CHILEXPRESS", "99123456789", NOW);
		UUID adminId = UUID.randomUUID();

		insertCorrection(orderId, 1, adminId, null, null, "CHILEXPRESS", "99123456789");

		assertThatThrownBy(() -> insertCorrection(orderId, 1, adminId, "CHILEXPRESS", "99123456789", "STARKEN", "ST-9999"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("shipment_corrections_order_sequence_uk");

		assertThatThrownBy(() -> insertCorrection(orderId, 2, adminId, "CHILEXPRESS", null, "STARKEN", "ST-9999"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("shipment_corrections_previous_ck");

		assertThatThrownBy(() -> insertCorrection(orderId, 2, adminId, "CHILEXPRESS", "99123456789", "CHILEXPRESS", "99123456789"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("shipment_corrections_diff_ck");
	}

	@Test
	@DisplayName("admin_audit_entries acepta ORDER_SHIPMENT con valor anterior nulo")
	void auditEntriesAcceptOrderShipmentWithNullPrevious() {
		int updated = jdbc.update("""
				INSERT INTO admin_audit_entries
				  (id, change_type, actor_id, actor_email, resource_type, resource_id, previous_value, new_value, occurred_at)
				VALUES (?, 'ORDER_SHIPMENT', ?, 'admin@mangateca.cl', 'ORDER', ?, NULL, 'CHILEXPRESS 99123456789', ?)
				""", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(NOW));
		assertThat(updated).isEqualTo(1);
	}

	private UUID insertPreV19Order(String status, long total) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region,
				  ship_phone, created_at, payment_deadline, updated_at)
				VALUES (?, ?, 'c@example.com', ?, NULL, ?, 1, 'Ana', 'Calle 1', NULL, 'Providencia',
				  'Metropolitana', '+56911111111', ?, ?, ?)
				""", id, UUID.randomUUID(), status, total, Timestamp.from(NOW),
				Timestamp.from(NOW.plusSeconds(1800)), Timestamp.from(NOW));
		return id;
	}

	private UUID insertOrder(
			String status, long total, long shippingCost, String carrier, String tracking, Instant shippedAt) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total, shipping_cost,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region,
				  ship_phone, shipment_carrier, shipment_tracking_number, shipped_at,
				  created_at, payment_deadline, updated_at)
				VALUES (?, ?, 'c@example.com', ?, NULL, ?, ?, 1, 'Ana', 'Calle 1', NULL, 'Providencia',
				  'Metropolitana', '+56911111111', ?, ?, ?, ?, ?, ?)
				""", id, UUID.randomUUID(), status, total, shippingCost, carrier, tracking,
				shippedAt == null ? null : Timestamp.from(shippedAt),
				Timestamp.from(NOW), Timestamp.from(NOW.plusSeconds(1800)), Timestamp.from(NOW));
		return id;
	}

	private void insertCorrection(
			UUID orderId, int sequence, UUID adminId,
			String prevCarrier, String prevTracking, String carrier, String tracking) {
		jdbc.update("""
				INSERT INTO shipment_corrections
				  (id, order_id, sequence, admin_id, admin_email, previous_carrier, previous_tracking_number,
				   carrier, tracking_number, corrected_at)
				VALUES (?, ?, ?, ?, 'admin@mangateca.cl', ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), orderId, sequence, adminId, prevCarrier, prevTracking, carrier, tracking,
				Timestamp.from(NOW));
	}

}

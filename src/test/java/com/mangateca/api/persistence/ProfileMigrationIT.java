package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.mangateca.api.TestcontainersConfiguration;

/**
 * Verifica V9 sobre una base nueva migrada hasta V8 con un usuario previo y luego hasta la ultima version (la base
 * por defecto del contexto no se toca).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProfileMigrationIT {

	private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	private TransactionTemplate tx;

	private UUID previousUserId;

	@BeforeAll
	void migrateFreshDatabaseThroughV9() {
		contextJdbc.execute("CREATE DATABASE profile_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/profile_migration$1"), container.getUsername(),
				container.getPassword());
		jdbc = new JdbcTemplate(dataSource);
		tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

		Flyway.configure().dataSource(dataSource).target("8").load().migrate();
		previousUserId = insertUser();

		Flyway.configure()
			.dataSource(dataSource)
			.configuration(java.util.Map.of("flyway.postgresql.transactional.lock", "false"))
			.load()
			.migrate();
	}

	private UUID insertUser() {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at)
				VALUES (?, ?, 'Ana', '{bcrypt}hash', 'CUSTOMER', ?, ?)
				""", id, "u" + id + "@example.com", utc(NOW), utc(NOW));
		return id;
	}

	private UUID insertAddress(UUID userId, boolean isDefault) {
		return insertAddress(userId, isDefault, "+56912345678", "RM", null);
	}

	private UUID insertAddress(UUID userId, boolean isDefault, String phone, String region,
			@Nullable String postalCode) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO shipping_addresses (id, user_id, recipient, phone, street, complement, commune, region,
				  postal_code, is_default, created_at, updated_at)
				VALUES (?, ?, 'Ana', ?, 'Av. Siempre Viva 742', NULL, 'Providencia', ?, ?, ?, ?, ?)
				""", id, userId, phone, region, postalCode, isDefault, utc(NOW), utc(NOW));
		return id;
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	@Test
	@DisplayName("data-model §1: users.phone es VARCHAR(16) NULL y las filas previas quedan en NULL")
	void shouldAddNullablePhoneToUsers() {
		Map<String, Object> column = jdbc.queryForMap("""
				SELECT data_type, character_maximum_length, is_nullable FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'users' AND column_name = 'phone'
				""");

		assertThat(column).containsEntry("data_type", "character varying")
			.containsEntry("character_maximum_length", 16)
			.containsEntry("is_nullable", "YES");
		assertThat(jdbc.queryForObject("SELECT phone IS NULL FROM users WHERE id = ?", Boolean.class,
				previousUserId))
			.isTrue();
	}

	@Test
	@DisplayName("data-model §1: users_phone_ck rechaza telefonos sin '+' o cortos y acepta E.164")
	void shouldCheckUserPhoneFormat() {
		UUID userId = insertUser();

		assertThatThrownBy(() -> jdbc.update("UPDATE users SET phone = '56912345678' WHERE id = ?", userId))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("UPDATE users SET phone = '+5691234' WHERE id = ?", userId))
			.isInstanceOf(DataAccessException.class);
		assertThatCode(() -> jdbc.update("UPDATE users SET phone = '+56912345678' WHERE id = ?", userId))
			.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("data-model §5: shipping_addresses tiene las columnas con su tipo y nulabilidad")
	void shouldCreateShippingAddressesWithExpectedColumns() {
		List<Map<String, Object>> rows = jdbc.queryForList("""
				SELECT column_name, data_type, is_nullable FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'shipping_addresses'
				ORDER BY ordinal_position
				""");

		assertThat(rows).extracting(r -> r.get("column_name") + "|" + r.get("data_type") + "|" + r.get("is_nullable"))
			.containsExactly("id|uuid|NO", "user_id|uuid|NO", "recipient|character varying|NO",
					"phone|character varying|NO", "street|character varying|NO", "complement|character varying|YES",
					"commune|character varying|NO", "region|character varying|NO", "postal_code|character|YES",
					"is_default|boolean|NO", "created_at|timestamp with time zone|NO",
					"updated_at|timestamp with time zone|NO");
	}

	@Test
	@DisplayName("data-model §5: los CHECK rechazan telefono sin '+', region desconocida y codigo postal invalido")
	void shouldCheckShippingAddressValues() {
		UUID userId = insertUser();

		assertThatThrownBy(() -> insertAddress(userId, false, "56912345678", "RM", null))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> insertAddress(userId, false, "+56912345678", "XX", null))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> insertAddress(userId, false, "+56912345678", "RM", "123456"))
			.isInstanceOf(DataAccessException.class);
		assertThatCode(() -> insertAddress(userId, false, "+56912345678", "MA", "1234567"))
			.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("data-model §5: borrar el usuario borra sus direcciones (ON DELETE CASCADE)")
	void shouldCascadeDeleteAddressesWithUser() {
		UUID userId = insertUser();
		insertAddress(userId, true);
		insertAddress(userId, false);

		jdbc.update("DELETE FROM users WHERE id = ?", userId);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM shipping_addresses WHERE user_id = ?", Integer.class,
				userId))
			.isZero();
	}

	@Test
	@DisplayName("R6: dos predeterminadas del mismo usuario se rechazan al confirmar, no en el INSERT")
	void shouldRejectTwoDefaultsAtCommit() {
		UUID userId = insertUser();

		assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
			insertAddress(userId, true);
			assertThatCode(() -> insertAddress(userId, true)).doesNotThrowAnyException();
		})).isInstanceOf(TransactionSystemException.class)
			.rootCause()
			.hasMessageContaining("shipping_addresses_one_default_ex");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM shipping_addresses WHERE user_id = ?", Integer.class,
				userId))
			.isZero();
	}

	@Test
	@DisplayName("R6: marcar la nueva y luego desmarcar la vieja en una transaccion confirma")
	void shouldAcceptSwitchingDefaultWithinTransaction() {
		UUID userId = insertUser();
		UUID previous = insertAddress(userId, true);

		assertThatCode(() -> tx.executeWithoutResult(status -> {
			insertAddress(userId, true);
			jdbc.update("UPDATE shipping_addresses SET is_default = false WHERE id = ?", previous);
		})).doesNotThrowAnyException();

		assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM shipping_addresses WHERE user_id = ? AND is_default", Integer.class, userId))
			.isEqualTo(1);
	}

	@Test
	@DisplayName("R6: dos usuarios distintos con una predeterminada cada uno confirman")
	void shouldAcceptOneDefaultPerUser() {
		UUID first = insertUser();
		UUID second = insertUser();

		assertThatCode(() -> tx.executeWithoutResult(status -> {
			insertAddress(first, true);
			insertAddress(second, true);
		})).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("R6 / R7: restriccion diferida e indice de listado con nombre")
	void shouldCreateNamedConstraintAndIndex() {
		assertThat(jdbc.queryForObject("""
				SELECT condeferrable AND condeferred FROM pg_constraint
				WHERE conname = 'shipping_addresses_one_default_ex' AND contype = 'x'
				""", Boolean.class)).isTrue();
		assertThat(jdbc.queryForObject(
				"SELECT indexdef FROM pg_indexes WHERE indexname = 'shipping_addresses_user_created_idx'",
				String.class))
			.contains("(user_id, created_at DESC, id DESC)");
	}

}

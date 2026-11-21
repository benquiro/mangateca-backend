package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;

@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest
class FlywayMigrationIT {

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	@DisplayName("FR-005 / US2: V1 aplicada con exito en flyway_schema_history")
	void shouldHaveAppliedV1Successfully() {
		Boolean success = jdbc.queryForObject(
				"SELECT success FROM flyway_schema_history WHERE version = '1'", Boolean.class);

		assertThat(success).isTrue();
	}

	@Test
	@DisplayName("FR-006 / data-model 1: event_publication tiene las 9 columnas con tipo y nulabilidad")
	void shouldCreateEventPublicationWithExpectedColumns() {
		List<Map<String, Object>> rows = jdbc.queryForList("""
				SELECT column_name, data_type, is_nullable
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'event_publication'
				ORDER BY ordinal_position
				""");

		assertThat(rows).extracting(r -> r.get("column_name") + "|" + r.get("data_type") + "|" + r.get("is_nullable"))
			.containsExactly(
					"id|uuid|NO",
					"listener_id|text|NO",
					"event_type|text|NO",
					"serialized_event|text|NO",
					"publication_date|timestamp with time zone|NO",
					"completion_date|timestamp with time zone|YES",
					"status|text|YES",
					"completion_attempts|integer|YES",
					"last_resubmission_date|timestamp with time zone|YES");
	}

	@Test
	@DisplayName("FR-006 / data-model 1: existen los indices de event_publication")
	void shouldCreateEventPublicationIndexes() {
		List<String> indexes = jdbc.queryForList(
				"SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'event_publication'",
				String.class);

		assertThat(indexes).contains("event_publication_serialized_event_hash_idx",
				"event_publication_by_completion_date_idx");
	}

	@Test
	@DisplayName("FR-006: sin tablas de negocio ajenas a plataforma, identidad (V2), catalogo (V3), inventario (V5), carrito (V6), ordenes (V7), reembolsos (V8), direcciones (V9), auditoria (V11), resenas (V13) y lista de deseos (V14) y recuperacion de cuenta (V16) y boletin (V31) y devoluciones (V32) y roles de autor (V40) en el esquema public")
	void shouldNotCreateBusinessTables() {
		List<String> tables = jdbc.queryForList(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

		assertThat(tables).containsExactlyInAnyOrder("flyway_schema_history", "event_publication", "users",
				"refresh_tokens", "products", "authors", "publishers", "genres", "series", "product_authors",
				"product_author_roles", "product_genres", "stock_levels", "stock_movements", "carts", "cart_items", "orders", "order_lines",
				"order_status_changes", "shipment_corrections", "payment_attempts", "payment_idempotency_keys", "payment_notifications", "refunds", "shipping_addresses", "admin_audit_entries", "reviews", "wishlist_items", "restock_alerts", "password_recovery_tokens", "restock_email_preferences", "restock_email_log", "shedlock", "product_metrics", "product_images", "collections", "collection_products", "product_offers", "newsletter_subscriptions", "contact_messages", "return_requests", "return_request_lines");
	}

	@Test
	@DisplayName("FR-006 / R3: solo plpgsql y las extensiones de V3, V20 y V29 (btree_gist)")
	void shouldOnlyCreateExpectedExtensions() {
		List<String> extensions = jdbc.queryForList("SELECT extname FROM pg_extension", String.class);

		assertThat(extensions).containsExactlyInAnyOrder("plpgsql", "unaccent", "pg_trgm", "fuzzystrmatch", "btree_gist");
	}

	@Test
	@DisplayName("FR-016 / V10: users.token_version es INTEGER NOT NULL DEFAULT 0 y rechaza valores negativos")
	void shouldAddTokenVersionColumnWithNonNegativeCheck() {
		Boolean applied = jdbc.queryForObject(
				"SELECT success FROM flyway_schema_history WHERE version = '10'", Boolean.class);
		Map<String, Object> column = jdbc.queryForMap("""
				SELECT data_type, is_nullable, column_default
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'users' AND column_name = 'token_version'
				""");

		assertThat(applied).isTrue();
		assertThat(column).containsEntry("data_type", "integer")
			.containsEntry("is_nullable", "NO")
			.containsEntry("column_default", "0");

		jdbc.update("""
				INSERT INTO users (id, email, display_name, password_hash, role, enabled,
				                   failed_login_attempts, created_at, updated_at)
				VALUES (gen_random_uuid(), 'v10-default@example.com', 'V10', 'hash', 'CUSTOMER', true, 0, now(), now())
				""");
		Integer defaulted = jdbc.queryForObject(
				"SELECT token_version FROM users WHERE email = 'v10-default@example.com'", Integer.class);
		assertThat(defaulted).isZero();

		try {
			assertThatThrownBy(() -> jdbc.update(
					"UPDATE users SET token_version = -1 WHERE email = 'v10-default@example.com'"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("users_token_version_ck");
		}
		finally {
			jdbc.update("DELETE FROM users WHERE email = 'v10-default@example.com'");
		}
	}

}

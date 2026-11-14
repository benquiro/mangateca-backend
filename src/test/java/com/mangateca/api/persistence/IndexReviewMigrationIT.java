package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.TestcontainersConfiguration;

/**
 * Revisión de índices de la feature 025 (V15, research R11, FR-016 a FR-018, SC-007): los índices añadidos existen con
 * sus columnas y predicado, el retirado ya no existe y ninguna clave primaria ni restricción única perdió su índice.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class IndexReviewMigrationIT {

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	@DisplayName("V15 está aplicada con éxito en flyway_schema_history")
	void v15IsApplied() {
		Boolean success = this.jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '15'",
				Boolean.class);

		assertThat(success).isTrue();
	}

	@Test
	@DisplayName("V16 está aplicada con éxito en flyway_schema_history")
	void v16IsApplied() {
		Boolean success = this.jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '16'",
				Boolean.class);

		assertThat(success).isTrue();
	}

	@Test
	@DisplayName("Los índices añadidos existen con sus columnas y su predicado")
	void createsTheReviewedIndexes() {
		assertThat(definition("products_publisher_idx")).contains("ON public.products").contains("(publisher_id)")
			.doesNotContainIgnoringCase("WHERE");
		assertThat(definition("products_status_created_idx")).contains("(status, created_at DESC, id DESC)")
			.doesNotContainIgnoringCase("WHERE");
		assertThat(definition("refresh_tokens_replaced_by_idx")).contains("(replaced_by)")
			.containsIgnoringCase("WHERE (replaced_by IS NOT NULL)");
		assertThat(definition("reviews_hidden_created_idx")).contains("(created_at DESC, id DESC)")
			.containsPattern("WHERE \\(\\(?status\\)?::text = 'HIDDEN'::text\\)");
		assertThat(definition("refresh_tokens_expires_at_idx")).contains("ON public.refresh_tokens USING btree (expires_at)")
			.doesNotContainIgnoringCase("WHERE");
		assertThat(definition("carts_updated_at_idx")).contains("ON public.carts USING btree (updated_at)")
			.doesNotContainIgnoringCase("WHERE");
	}

	@Test
	@DisplayName("La FK refresh_tokens_replaced_by_fkey usa ON DELETE SET NULL")
	void setsNullOnReplacedByDelete() {
		String deleteAction = this.jdbc.queryForObject("""
				SELECT c.confdeltype::text
				FROM pg_constraint c
				JOIN pg_namespace n ON n.oid = c.connamespace
				WHERE n.nspname = 'public' AND c.conname = 'refresh_tokens_replaced_by_fkey'
				""", String.class);

		assertThat(deleteAction).isEqualTo("n");
	}

	@Test
	@DisplayName("El índice parcial de editorial publicada fue sustituido por el completo")
	void dropsTheSupersededIndex() {
		Integer remaining = this.jdbc.queryForObject(
				"SELECT count(*) FROM pg_indexes WHERE schemaname = 'public' AND indexname = 'products_pub_publisher_idx'",
				Integer.class);

		assertThat(remaining).isZero();
	}

	@Test
	@DisplayName("Toda clave primaria y restricción única sigue teniendo su índice")
	void keepsEveryPrimaryKeyAndUniqueIndex() {
		List<String> missing = this.jdbc.queryForList("""
				SELECT c.conname
				FROM pg_constraint c
				JOIN pg_namespace n ON n.oid = c.connamespace
				WHERE n.nspname = 'public' AND c.contype IN ('p', 'u')
				  AND (c.conindid = 0 OR NOT EXISTS (SELECT 1 FROM pg_index i WHERE i.indexrelid = c.conindid))
				""", String.class);

		assertThat(missing).isEmpty();
	}

	@Test
	@DisplayName("Ningún índice no único queda cubierto por otro de la misma tabla (mismas columnas iniciales y mismo predicado)")
	void hasNoRedundantIndexes() {
		List<Map<String, Object>> redundant = this.jdbc.queryForList("""
				WITH idx AS (
				  SELECT p.tablename, p.indexname, i.indisunique AS is_unique,
				         regexp_replace(p.indexdef, '^.* USING ([a-z0-9]+) .*$', '\\1') AS method,
				         regexp_replace(regexp_replace(p.indexdef, '^.* USING [a-z0-9]+ \\(', ''), '\\).*$', '') AS columns,
				         coalesce(substring(p.indexdef FROM ' WHERE (.*)$'), '') AS predicate
				  FROM pg_indexes p
				  JOIN pg_class c ON c.relname = p.indexname AND c.relnamespace = 'public'::regnamespace
				  JOIN pg_index i ON i.indexrelid = c.oid
				  WHERE p.schemaname = 'public'
				)
				SELECT a.tablename, a.indexname AS covered, b.indexname AS covering
				FROM idx a
				JOIN idx b ON b.tablename = a.tablename AND b.indexname <> a.indexname
				  AND b.method = a.method AND b.predicate = a.predicate
				  AND (b.columns = a.columns OR b.columns LIKE a.columns || ',%')
				WHERE NOT a.is_unique
				""");

		assertThat(redundant).as("índices cubiertos por otro").isEmpty();
	}

	private String definition(String indexName) {
		List<String> definitions = this.jdbc.queryForList(
				"SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND indexname = ?", String.class,
				indexName);
		assertThat(definitions).as("índice %s", indexName).hasSize(1);
		return definitions.get(0);
	}

}

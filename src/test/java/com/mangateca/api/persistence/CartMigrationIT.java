package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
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
 * Verifica V6 sobre una base nueva migrada hasta V6 (la base por defecto del contexto no se toca).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CartMigrationIT {

	private static final Instant NOW = Instant.parse("2026-11-10T10:00:00Z");

	@Autowired
	private JdbcTemplate contextJdbc;

	@Autowired
	private PostgreSQLContainer container;

	private JdbcTemplate jdbc;

	private UUID publisherId;

	private UUID productA;

	private UUID productB;

	@BeforeAll
	void migrateFreshDatabaseThroughV6() {
		contextJdbc.execute("CREATE DATABASE cart_migration");
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/cart_migration$1"), container.getUsername(),
				container.getPassword());
		jdbc = new JdbcTemplate(dataSource);

		Flyway.configure().dataSource(dataSource).target("6").load().migrate();
		publisherId = UUID.randomUUID();
		jdbc.update("INSERT INTO publishers (id, name) VALUES (?, 'Editorial')", publisherId);
		productA = insertProduct("Producto A");
		productB = insertProduct("Producto B");
	}

	private UUID insertProduct(String title) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO products (id, type, status, title, synopsis, price, language, page_count,
				  publication_date, cover_url, publisher_id, created_at, updated_at, first_published_at)
				VALUES (?, 'MANGA', 'PUBLISHED', ?, 'Sinopsis', 1050, 'es', 100, DATE '2020-01-01',
				  'https://example.com/cover.jpg', ?, ?, ?, ?)
				""", id, title, publisherId, utc(NOW), utc(NOW), utc(NOW));
		return id;
	}

	private UUID insertCart(UUID customerId) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO carts (id, customer_id, created_at, updated_at) VALUES (?, ?, ?, ?)", id, customerId,
				utc(NOW), utc(NOW));
		return id;
	}

	private void insertLine(UUID cartId, UUID productId, int quantity, int position) {
		jdbc.update("""
				INSERT INTO cart_items (id, cart_id, product_id, quantity, position, added_at)
				VALUES (?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), cartId, productId, quantity, position, utc(NOW));
	}

	private long countLines(UUID cartId) {
		return jdbc.queryForObject("SELECT count(*) FROM cart_items WHERE cart_id = ?", Long.class, cartId);
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	@Test
	@DisplayName("data-model §1: restricciones con nombre de carts y cart_items")
	void shouldCreateNamedConstraints() {
		List<String> constraints = jdbc.queryForList("""
				SELECT conname FROM pg_constraint
				WHERE conrelid IN ('carts'::regclass, 'cart_items'::regclass)
				""", String.class);

		assertThat(constraints).contains("carts_customer_id_uk", "cart_items_cart_id_fkey",
				"cart_items_product_id_fkey", "cart_items_quantity_ck", "cart_items_position_ck",
				"cart_items_cart_product_uk", "cart_items_cart_position_uk");
	}

	@Test
	@DisplayName("data-model §1: indice de cart_items por producto para la cascada")
	void shouldCreateProductIndex() {
		List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
				String.class);

		assertThat(indexes).contains("cart_items_product_id_idx");
	}

	@Test
	@DisplayName("FR-001: un segundo carrito del mismo cliente viola carts_customer_id_uk")
	void shouldRejectSecondCartForSameCustomer() {
		UUID customerId = UUID.randomUUID();
		insertCart(customerId);

		assertThatThrownBy(() -> insertCart(customerId)).hasMessageContaining("carts_customer_id_uk");
	}

	@Test
	@DisplayName("FR-007: cantidad 0 u 11 viola cart_items_quantity_ck y posicion 0 viola cart_items_position_ck")
	void shouldRejectOutOfRangeQuantityAndPosition() {
		UUID cartId = insertCart(UUID.randomUUID());

		assertThatThrownBy(() -> insertLine(cartId, productA, 0, 1)).hasMessageContaining("cart_items_quantity_ck");
		assertThatThrownBy(() -> insertLine(cartId, productA, 11, 1)).hasMessageContaining("cart_items_quantity_ck");
		assertThatThrownBy(() -> insertLine(cartId, productA, 1, 0)).hasMessageContaining("cart_items_position_ck");
	}

	@Test
	@DisplayName("FR-003: producto o posicion repetidos en un carrito violan sus restricciones unicas")
	void shouldRejectDuplicatedProductOrPosition() {
		UUID cartId = insertCart(UUID.randomUUID());
		insertLine(cartId, productA, 1, 1);

		assertThatThrownBy(() -> insertLine(cartId, productA, 2, 2))
			.hasMessageContaining("cart_items_cart_product_uk");
		assertThatThrownBy(() -> insertLine(cartId, productB, 2, 1))
			.hasMessageContaining("cart_items_cart_position_uk");
	}

	@Test
	@DisplayName("R11: borrar un carrito o un producto borra sus lineas en cascada")
	void shouldCascadeCartAndProductDeletion() {
		UUID cartId = insertCart(UUID.randomUUID());
		insertLine(cartId, productA, 1, 1);
		UUID otherCartId = insertCart(UUID.randomUUID());
		UUID doomedProduct = insertProduct("Producto a eliminar");
		insertLine(otherCartId, productA, 1, 1);
		insertLine(otherCartId, doomedProduct, 2, 2);

		jdbc.update("DELETE FROM carts WHERE id = ?", cartId);
		jdbc.update("DELETE FROM products WHERE id = ?", doomedProduct);

		assertThat(countLines(cartId)).isZero();
		assertThat(countLines(otherCartId)).isOne();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM cart_items WHERE product_id = ?", Long.class,
				doomedProduct))
			.isZero();
	}

}

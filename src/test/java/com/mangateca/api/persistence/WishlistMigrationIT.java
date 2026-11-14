package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Verifica las tablas de V14: columnas, claves, unicidad, CHECK e índices (FR-003, FR-011; R10). */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WishlistMigrationIT {

  private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

  @Autowired private JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM restock_alerts");
    jdbc.update("DELETE FROM wishlist_items");
  }

  @Test
  @DisplayName("V14 está aplicada con éxito en flyway_schema_history")
  void migrationIsApplied() {
    Boolean success =
        jdbc.queryForObject(
            "SELECT success FROM flyway_schema_history WHERE version = '14'", Boolean.class);

    assertThat(success).isTrue();
  }

  @Test
  @DisplayName("wishlist_items tiene las columnas del modelo de datos y PK (customer_id, product_id)")
  void wishlistItemsColumnsAndPrimaryKey() {
    List<Map<String, Object>> columns = columns("wishlist_items");

    assertThat(columns).hasSize(3);
    assertColumn(columns, "customer_id", "uuid", "NO");
    assertColumn(columns, "product_id", "uuid", "NO");
    assertColumn(columns, "added_at", "timestamp with time zone", "NO");
    UUID customer = UUID.randomUUID();
    UUID product = UUID.randomUUID();
    insertItem(customer, product);

    assertThatThrownBy(() -> insertItem(customer, product))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("wishlist_items_pk");
    assertThat(insertItem(customer, UUID.randomUUID())).isEqualTo(1);
    assertThat(insertItem(UUID.randomUUID(), product)).isEqualTo(1);
  }

  @Test
  @DisplayName("restock_alerts tiene las columnas del modelo de datos")
  void restockAlertsColumns() {
    List<Map<String, Object>> columns = columns("restock_alerts");

    assertThat(columns).hasSize(6);
    assertColumn(columns, "id", "uuid", "NO");
    assertColumn(columns, "customer_id", "uuid", "NO");
    assertColumn(columns, "product_id", "uuid", "NO");
    assertColumn(columns, "stock_version", "bigint", "NO");
    assertColumn(columns, "created_at", "timestamp with time zone", "NO");
    assertColumn(columns, "read", "boolean", "NO");
  }

  @Test
  @DisplayName("Un aviso duplicado de (cliente, producto, versión) falla con su única")
  void rejectsDuplicateAlert() {
    UUID customer = UUID.randomUUID();
    UUID product = UUID.randomUUID();
    insertAlert(customer, product, 3);

    assertThatThrownBy(() -> insertAlert(customer, product, 3))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("restock_alerts_customer_product_version_uk");
    assertThat(insertAlert(customer, product, 4)).isEqualTo(1);
    assertThat(insertAlert(UUID.randomUUID(), product, 3)).isEqualTo(1);
  }

  @Test
  @DisplayName("stock_version debe ser al menos 1")
  void rejectsStockVersionZero() {
    assertThatThrownBy(() -> insertAlert(UUID.randomUUID(), UUID.randomUUID(), 0))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("restock_alerts_stock_version_ck");
    assertThat(insertAlert(UUID.randomUUID(), UUID.randomUUID(), 1)).isEqualTo(1);
  }

  @Test
  @DisplayName("Existen los cuatro índices de consulta")
  void createsTheQueryIndexes() {
    List<Map<String, Object>> indexes =
        jdbc.queryForList(
            """
            SELECT indexname, indexdef FROM pg_indexes
            WHERE tablename IN ('wishlist_items', 'restock_alerts')
            """);

    assertThat(indexes)
        .extracting(i -> (String) i.get("indexname"))
        .contains(
            "wishlist_items_customer_added_idx",
            "wishlist_items_product_idx",
            "restock_alerts_customer_created_idx",
            "restock_alerts_customer_unread_idx");
    assertThat(definition(indexes, "wishlist_items_customer_added_idx"))
        .contains("customer_id", "added_at DESC", "product_id DESC");
    assertThat(definition(indexes, "wishlist_items_product_idx")).contains("(product_id)");
    assertThat(definition(indexes, "restock_alerts_customer_created_idx"))
        .contains("customer_id", "created_at DESC", "id DESC");
    assertThat(definition(indexes, "restock_alerts_customer_unread_idx"))
        .contains("(customer_id)", "WHERE (NOT read)");
  }

  @Test
  @DisplayName("Ninguna clave foránea sale de las dos tablas (R10)")
  void hasNoForeignKeys() {
    Long foreignKeys =
        jdbc.queryForObject(
            """
            SELECT count(*) FROM information_schema.table_constraints
            WHERE table_name IN ('wishlist_items', 'restock_alerts')
              AND constraint_type = 'FOREIGN KEY'
            """,
            Long.class);

    assertThat(foreignKeys).isZero();
  }

  private List<Map<String, Object>> columns(String table) {
    return jdbc.queryForList(
        """
        SELECT column_name, data_type, is_nullable
        FROM information_schema.columns
        WHERE table_name = ?
        """,
        table);
  }

  private int insertItem(UUID customerId, UUID productId) {
    return jdbc.update(
        "INSERT INTO wishlist_items (customer_id, product_id, added_at) VALUES (?, ?, ?)",
        customerId,
        productId,
        Timestamp.from(NOW));
  }

  private int insertAlert(UUID customerId, UUID productId, long stockVersion) {
    return jdbc.update(
        """
        INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read)
        VALUES (?, ?, ?, ?, ?, false)
        """,
        UUID.randomUUID(),
        customerId,
        productId,
        stockVersion,
        Timestamp.from(NOW));
  }

  private static String definition(List<Map<String, Object>> indexes, String name) {
    return indexes.stream()
        .filter(i -> name.equals(i.get("indexname")))
        .map(i -> (String) i.get("indexdef"))
        .findFirst()
        .orElseThrow();
  }

  private static void assertColumn(
      List<Map<String, Object>> columns, String name, String type, String nullable) {
    assertThat(columns)
        .anySatisfy(
            c -> {
              assertThat(c.get("column_name")).isEqualTo(name);
              assertThat(c.get("data_type")).isEqualTo(type);
              assertThat(c.get("is_nullable")).isEqualTo(nullable);
            });
  }
}

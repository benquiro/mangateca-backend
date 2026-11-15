package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Verifica la tabla de V11: columnas, restricciones de coherencia e índices. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AdminAuditMigrationIT {

  private static final String INSERT =
      """
      INSERT INTO admin_audit_entries
        (id, change_type, actor_id, actor_email, resource_type, resource_id,
         previous_value, new_value, occurred_at)
      VALUES (?, ?, ?, 'admin@mangateca.example', ?, ?, ?, ?, ?)
      """;

  @Autowired private JdbcTemplate jdbc;

  @Test
  @DisplayName("V11 crea las columnas con los tipos y la nulabilidad del modelo de datos")
  void columnsMatchTheDataModel() {
    List<Map<String, Object>> columns =
        jdbc.queryForList(
            """
            SELECT column_name, data_type, character_maximum_length, is_nullable
            FROM information_schema.columns
            WHERE table_name = 'admin_audit_entries'
            """);

    assertThat(columns).hasSize(12);
    assertColumn(columns, "id", "uuid", null, "NO");
    assertColumn(columns, "change_type", "character varying", 20, "NO");
    assertColumn(columns, "actor_id", "uuid", null, "NO");
    assertColumn(columns, "actor_email", "character varying", 254, "NO");
    assertColumn(columns, "resource_type", "character varying", 10, "NO");
    assertColumn(columns, "resource_id", "uuid", null, "NO");
    assertColumn(columns, "previous_value", "character varying", 64, "YES");
    assertColumn(columns, "new_value", "character varying", 64, "NO");
    assertColumn(columns, "reason", "character varying", 10, "YES");
    assertColumn(columns, "note", "character varying", 500, "YES");
    assertColumn(columns, "refund_reference", "character varying", 64, "YES");
    assertColumn(columns, "occurred_at", "timestamp with time zone", null, "NO");
    assertThat(
            jdbc.queryForObject(
                """
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'admin_audit_entries' AND constraint_type = 'PRIMARY KEY'
                """,
                Long.class))
        .isEqualTo(1L);
  }

  @Test
  @DisplayName("Se rechazan tipo de cambio o tipo de recurso desconocidos")
  void rejectsUnknownTypes() {
    assertThatThrownBy(() -> insert("FOO", "PRODUCT", "1", "2"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insert("PRODUCT_PRICE", "FOO", "1", "2"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Se rechaza un valor anterior igual al nuevo")
  void rejectsEqualValues() {
    assertThatThrownBy(() -> insert("STOCK_ADJUSTMENT", "PRODUCT", "5", "5"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Un valor anterior nulo solo se acepta en PRODUCT_PRICE")
  void previousValueMayBeNullOnlyForPrice() {
    assertThatThrownBy(() -> insert("ORDER_STATUS", "ORDER", null, "SHIPPED"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insert("STOCK_ADJUSTMENT", "PRODUCT", null, "3"))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(insert("PRODUCT_PRICE", "PRODUCT", null, "9990 CLP")).isEqualTo(1);
  }

  @Test
  @DisplayName("El tipo de recurso debe corresponder al tipo de cambio")
  void rejectsResourceTypeThatDoesNotMatchTheChange() {
    assertThatThrownBy(() -> insert("STOCK_ADJUSTMENT", "ORDER", "1", "2"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insert("PRODUCT_PRICE", "ACCOUNT", "1 CLP", "2 CLP"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insert("ORDER_STATUS", "PRODUCT", "PAID", "SHIPPED"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insert("ACCOUNT_ROLE", "ORDER", "CUSTOMER", "ADMIN"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insert("ACCOUNT_STATUS", "PRODUCT", "ENABLED", "BLOCKED"))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(insert("ACCOUNT_STATUS", "ACCOUNT", "ENABLED", "BLOCKED")).isEqualTo(1);
    assertThat(insert("ORDER_STATUS", "ORDER", "PAID", "SHIPPED")).isEqualTo(1);
  }

  @Test
  @DisplayName("Existen los cuatro índices de consulta")
  void createsTheQueryIndexes() {
    List<String> indexes =
        jdbc.queryForList(
            "SELECT indexname FROM pg_indexes WHERE tablename = 'admin_audit_entries'",
            String.class);

    assertThat(indexes)
        .contains(
            "admin_audit_entries_occurred_idx",
            "admin_audit_entries_resource_idx",
            "admin_audit_entries_actor_idx",
            "admin_audit_entries_change_type_idx");
  }

  @Test
  @DisplayName("H14 / V22: admin_audit_entries rechaza UPDATE, DELETE y TRUNCATE por disparador")
  void rejectsUpdateDeleteAndTruncateAsAppendOnly() {
    assertThat(
            jdbc.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '22'", Boolean.class))
        .isTrue();

    UUID actorId = UUID.randomUUID();
    UUID resourceId = UUID.randomUUID();
    jdbc.update(
        INSERT,
        UUID.randomUUID(),
        "PRODUCT_PRICE",
        actorId,
        "PRODUCT",
        resourceId,
        "10 CLP",
        "20 CLP",
        java.sql.Timestamp.from(Instant.now()));

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE admin_audit_entries SET note = 'tampered' WHERE actor_id = ?",
                    actorId))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("admin_audit_entries is append-only");
    assertThatThrownBy(
            () -> jdbc.update("DELETE FROM admin_audit_entries WHERE actor_id = ?", actorId))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("admin_audit_entries is append-only");
    assertThatThrownBy(() -> jdbc.execute("TRUNCATE TABLE admin_audit_entries"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("admin_audit_entries is append-only");
  }

  private int insert(String changeType, String resourceType, String previous, String current) {
    return jdbc.update(
        INSERT,
        UUID.randomUUID(),
        changeType,
        UUID.randomUUID(),
        resourceType,
        UUID.randomUUID(),
        previous,
        current,
        java.sql.Timestamp.from(Instant.now()));
  }

  private static void assertColumn(
      List<Map<String, Object>> columns,
      String name,
      String dataType,
      Integer maxLength,
      String nullable) {
    Map<String, Object> column =
        columns.stream().filter(c -> name.equals(c.get("column_name"))).findFirst().orElseThrow();
    assertThat(column.get("data_type")).as(name + " type").isEqualTo(dataType);
    assertThat(column.get("is_nullable")).as(name + " nullable").isEqualTo(nullable);
    if (maxLength != null) {
      assertThat(((Number) column.get("character_maximum_length")).intValue())
          .as(name + " length")
          .isEqualTo(maxLength);
    }
  }
}

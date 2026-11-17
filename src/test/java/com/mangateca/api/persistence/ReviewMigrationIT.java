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

/** Verifica la tabla de V13: columnas, restricciones de coherencia, unicidad e índices. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReviewMigrationIT {

  private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

  @Autowired private JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM reviews");
  }

  @Test
  @DisplayName("V13 está aplicada con éxito en flyway_schema_history")
  void migrationIsApplied() {
    Boolean success =
        jdbc.queryForObject(
            "SELECT success FROM flyway_schema_history WHERE version = '13'", Boolean.class);

    assertThat(success).isTrue();
  }

  @Test
  @DisplayName("V13 crea las columnas con los tipos y la nulabilidad del modelo de datos")
  void columnsMatchTheDataModel() {
    List<Map<String, Object>> columns =
        jdbc.queryForList(
            """
            SELECT column_name, data_type, character_maximum_length, is_nullable
            FROM information_schema.columns
            WHERE table_name = 'reviews'
            """);

    assertThat(columns).hasSize(12);
    assertColumn(columns, "id", "uuid", null, "NO");
    assertColumn(columns, "product_id", "uuid", null, "NO");
    assertColumn(columns, "author_id", "uuid", null, "NO");
    assertColumn(columns, "rating", "smallint", null, "NO");
    assertColumn(columns, "title", "character varying", 100, "YES");
    assertColumn(columns, "comment", "character varying", 2000, "YES");
    assertColumn(columns, "status", "character varying", 16, "NO");
    assertColumn(columns, "created_at", "timestamp with time zone", null, "NO");
    assertColumn(columns, "edited_at", "timestamp with time zone", null, "YES");
    assertColumn(columns, "hidden_reason", "character varying", 500, "YES");
    assertColumn(columns, "hidden_by", "uuid", null, "YES");
    assertColumn(columns, "hidden_at", "timestamp with time zone", null, "YES");
    assertThat(
            jdbc.queryForObject(
                """
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'reviews' AND constraint_type = 'PRIMARY KEY'
                """,
                Long.class))
        .isEqualTo(1L);
  }

  @Test
  @DisplayName("Se rechaza una calificación fuera de 1..5")
  void rejectsRatingOutOfRange() {
    assertThatThrownBy(() -> visible(UUID.randomUUID(), UUID.randomUUID(), 0, "ok"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> visible(UUID.randomUUID(), UUID.randomUUID(), 6, "ok"))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(visible(UUID.randomUUID(), UUID.randomUUID(), 1, "ok")).isEqualTo(1);
    assertThat(visible(UUID.randomUUID(), UUID.randomUUID(), 5, "ok")).isEqualTo(1);
  }

  @Test
  @DisplayName("Se rechaza un comentario con solo espacios, pero se acepta ausente")
  void rejectsBlankComment() {
    assertThatThrownBy(() -> visible(UUID.randomUUID(), UUID.randomUUID(), 3, "   "))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(visible(UUID.randomUUID(), UUID.randomUUID(), 3, null)).isEqualTo(1);
  }

  @Test
  @DisplayName("Se rechaza un estado desconocido")
  void rejectsUnknownStatus() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    """
                    INSERT INTO reviews (id, product_id, author_id, rating, status, created_at)
                    VALUES (?, ?, ?, 3, 'DELETED', ?)
                    """,
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    Timestamp.from(NOW)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Los datos de ocultación son coherentes con el estado")
  void rejectsIncoherentHiddenData() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    """
                    INSERT INTO reviews (id, product_id, author_id, rating, status, created_at,
                                         hidden_reason, hidden_by, hidden_at)
                    VALUES (?, ?, ?, 3, 'HIDDEN', ?, 'Motivo', NULL, ?)
                    """,
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    Timestamp.from(NOW),
                    Timestamp.from(NOW)))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    """
                    INSERT INTO reviews (id, product_id, author_id, rating, status, created_at,
                                         hidden_reason)
                    VALUES (?, ?, ?, 3, 'VISIBLE', ?, 'Motivo')
                    """,
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    Timestamp.from(NOW)))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(
            jdbc.update(
                """
                INSERT INTO reviews (id, product_id, author_id, rating, status, created_at,
                                     hidden_reason, hidden_by, hidden_at)
                VALUES (?, ?, ?, 3, 'HIDDEN', ?, 'Motivo', ?, ?)
                """,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                Timestamp.from(NOW),
                UUID.randomUUID(),
                Timestamp.from(NOW)))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("La fecha de edición no puede ser anterior a la de creación")
  void rejectsEditBeforeCreation() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    """
                    INSERT INTO reviews (id, product_id, author_id, rating, status, created_at,
                                         edited_at)
                    VALUES (?, ?, ?, 3, 'VISIBLE', ?, ?)
                    """,
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    Timestamp.from(NOW),
                    Timestamp.from(NOW.minusSeconds(1))))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Un autor solo puede reseñar un producto una vez")
  void authorAndProductAreUnique() {
    UUID product = UUID.randomUUID();
    UUID author = UUID.randomUUID();
    visible(product, author, 4, "primera");

    assertThatThrownBy(() -> visible(product, author, 5, "segunda"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("reviews_author_product_uk");

    assertThat(visible(product, UUID.randomUUID(), 5, "otro autor")).isEqualTo(1);
    assertThat(visible(UUID.randomUUID(), author, 5, "otro producto")).isEqualTo(1);
  }

  @Test
  @DisplayName("Existen los tres índices de consulta")
  void createsTheQueryIndexes() {
    List<Map<String, Object>> indexes =
        jdbc.queryForList(
            "SELECT indexname, indexdef FROM pg_indexes WHERE tablename = 'reviews'");

    assertThat(indexes)
        .extracting(i -> (String) i.get("indexname"))
        .contains(
            "reviews_product_created_idx",
            "reviews_product_rating_visible_idx",
            "reviews_created_idx");
    assertThat(definition(indexes, "reviews_product_created_idx"))
        .contains("product_id", "created_at DESC", "id DESC");
    assertThat(definition(indexes, "reviews_product_rating_visible_idx"))
        .contains("product_id", "rating", "VISIBLE");
    assertThat(definition(indexes, "reviews_created_idx")).contains("created_at DESC", "id DESC");
  }

  @Test
  @DisplayName("La tabla no tiene claves foráneas")
  void hasNoForeignKeys() {
    Long foreignKeys =
        jdbc.queryForObject(
            """
            SELECT count(*) FROM information_schema.table_constraints
            WHERE table_name = 'reviews' AND constraint_type = 'FOREIGN KEY'
            """,
            Long.class);

    assertThat(foreignKeys).isZero();
  }

  private int visible(UUID productId, UUID authorId, int rating, String comment) {
    return jdbc.update(
        """
        INSERT INTO reviews (id, product_id, author_id, rating, comment, status, created_at)
        VALUES (?, ?, ?, ?, ?, 'VISIBLE', ?)
        """,
        UUID.randomUUID(),
        productId,
        authorId,
        rating,
        comment,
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

package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Verifica el índice parcial de V12 sobre el instante de pago (feature 021, research R10). */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SalesReportIndexMigrationIT {

  @Autowired private JdbcTemplate jdbc;

  @Test
  @DisplayName("V12 está aplicada con éxito en flyway_schema_history")
  void v12IsApplied() {
    Boolean success =
        jdbc.queryForObject(
            "SELECT success FROM flyway_schema_history WHERE version = '12'", Boolean.class);

    assertThat(success).isTrue();
  }

  @Test
  @DisplayName("Existe el índice parcial sobre changed_at para las filas PAID")
  void createsThePartialPaidAtIndex() {
    String definition =
        jdbc.queryForObject(
            """
            SELECT indexdef FROM pg_indexes
            WHERE tablename = 'order_status_changes'
              AND indexname = 'order_status_changes_paid_at_idx'
            """,
            String.class);

    assertThat(definition).contains("changed_at").containsIgnoringCase("WHERE").contains("'PAID'");
    assertThat(definition).containsPattern("\\(\\(?status\\)?::text = 'PAID'::text\\)");
  }
}

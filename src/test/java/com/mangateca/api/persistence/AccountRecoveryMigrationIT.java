package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

/** Verifica las tablas de V16: CHECK, unicidad parcial y claves (FR-004, FR-005, FR-007, FR-028, FR-029). */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AccountRecoveryMigrationIT {

  private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");

  @Autowired private JdbcTemplate jdbc;

  private UUID userId;

  @BeforeEach
  void createUser() {
    userId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at)
        VALUES (?, ?, 'Recovery', 'x', 'CUSTOMER', ?, ?)
        """,
        userId,
        userId + "@recovery.test",
        Timestamp.from(NOW),
        Timestamp.from(NOW));
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM password_recovery_tokens");
    jdbc.update("DELETE FROM restock_email_preferences");
    jdbc.update("DELETE FROM restock_email_log");
    jdbc.update("DELETE FROM users WHERE id = ?", userId);
  }

  @Test
  @DisplayName("V16 está aplicada con éxito en flyway_schema_history")
  void migrationIsApplied() {
    Boolean success =
        jdbc.queryForObject(
            "SELECT success FROM flyway_schema_history WHERE version = '16'", Boolean.class);

    assertThat(success).isTrue();
  }

  @Test
  @DisplayName("token_hash debe medir exactamente 32 bytes")
  void rejectsWrongHashLength() {
    assertThatThrownBy(() -> insertToken(userId, new byte[31], NOW.plusSeconds(60), null, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("password_recovery_tokens_hash_length_ck");
    assertThat(insertToken(userId, hash(1), NOW.plusSeconds(60), null, null)).isEqualTo(1);
  }

  @Test
  @DisplayName("expires_at debe ser posterior a issued_at")
  void rejectsNonPositiveLifetime() {
    assertThatThrownBy(() -> insertToken(userId, hash(1), NOW, null, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("password_recovery_tokens_expiry_ck");
  }

  @Test
  @DisplayName("Un token no puede estar usado e invalidado a la vez")
  void rejectsUsedAndInvalidated() {
    assertThatThrownBy(() -> insertToken(userId, hash(1), NOW.plusSeconds(60), NOW, NOW))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("password_recovery_tokens_single_end_ck");
  }

  @Test
  @DisplayName("Solo un token no consumido por cuenta; uno usado o invalidado deja emitir otro")
  void allowsASingleLiveTokenPerUser() {
    insertToken(userId, hash(1), NOW.plusSeconds(60), null, null);

    assertThatThrownBy(() -> insertToken(userId, hash(2), NOW.plusSeconds(60), null, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("password_recovery_tokens_live_uk");
    jdbc.update("UPDATE password_recovery_tokens SET used_at = ?", Timestamp.from(NOW));
    assertThat(insertToken(userId, hash(2), NOW.plusSeconds(60), null, null)).isEqualTo(1);
    jdbc.update(
        "UPDATE password_recovery_tokens SET invalidated_at = ? WHERE used_at IS NULL",
        Timestamp.from(NOW));
    assertThat(insertToken(userId, hash(3), NOW.plusSeconds(60), null, null)).isEqualTo(1);
  }

  @Test
  @DisplayName("token_hash es único")
  void rejectsDuplicateHash() {
    insertToken(userId, hash(1), NOW.plusSeconds(60), NOW, null);

    assertThatThrownBy(() -> insertToken(userId, hash(1), NOW.plusSeconds(60), null, NOW))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("password_recovery_tokens_token_hash_uk");
  }

  @Test
  @DisplayName("restock_email_preferences.enabled es obligatorio")
  void preferenceEnabledIsMandatory() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO restock_email_preferences (customer_id, enabled, updated_at)"
                        + " VALUES (?, NULL, ?)",
                    UUID.randomUUID(),
                    Timestamp.from(NOW)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("restock_email_log tiene PK (customer_id, product_id)")
  void restockEmailLogPrimaryKey() {
    UUID customer = UUID.randomUUID();
    UUID product = UUID.randomUUID();
    insertLog(customer, product);

    assertThatThrownBy(() -> insertLog(customer, product))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("restock_email_log_pk");
    assertThat(insertLog(customer, UUID.randomUUID())).isEqualTo(1);
  }

  private int insertToken(
      UUID user, byte[] tokenHash, Instant expiresAt, Instant usedAt, Instant invalidatedAt) {
    return jdbc.update(
        """
        INSERT INTO password_recovery_tokens
          (id, user_id, token_hash, issued_at, expires_at, used_at, invalidated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID(),
        user,
        tokenHash,
        Timestamp.from(NOW),
        Timestamp.from(expiresAt),
        usedAt == null ? null : Timestamp.from(usedAt),
        invalidatedAt == null ? null : Timestamp.from(invalidatedAt));
  }

  private int insertLog(UUID customerId, UUID productId) {
    return jdbc.update(
        "INSERT INTO restock_email_log (customer_id, product_id, last_sent_at) VALUES (?, ?, ?)",
        customerId,
        productId,
        Timestamp.from(NOW));
  }

  private static byte[] hash(int seed) {
    byte[] bytes = new byte[32];
    bytes[0] = (byte) seed;
    return bytes;
  }
}

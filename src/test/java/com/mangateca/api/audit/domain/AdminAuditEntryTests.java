package com.mangateca.api.audit.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Invariantes de {@link AdminAuditEntry}, {@link AuditActor} y el contexto de una entrada. */
class AdminAuditEntryTests {

  private static final AuditActor ACTOR = new AuditActor(UUID.randomUUID(), "admin@mangateca.example");
  private static final UUID RESOURCE = UUID.randomUUID();
  private static final Instant AT = Instant.parse("2026-11-12T10:00:00Z");

  @ParameterizedTest(name = "{0} → recurso {1}")
  @CsvSource({
    "PRODUCT_PRICE, PRODUCT, 100 CLP, 200 CLP",
    "PRODUCT_STATUS, PRODUCT, DRAFT, PUBLISHED",
    "STOCK_ADJUSTMENT, PRODUCT, 3, 5",
    "ORDER_STATUS, ORDER, PAID, SHIPPED",
    "RETURN_STATUS, ORDER, PENDING, ACCEPTED",
    "REVIEW_STATUS, REVIEW, VISIBLE, HIDDEN",
    "ACCOUNT_ROLE, ACCOUNT, CUSTOMER, ADMIN",
    "ACCOUNT_STATUS, ACCOUNT, ENABLED, BLOCKED"
  })
  @DisplayName("Una entrada válida deriva el tipo de recurso del tipo de cambio")
  void derivesResourceTypeFromChangeType(
      AuditChangeType type, AuditResourceType resourceType, String previous, String current) {
    AdminAuditEntry entry =
        AdminAuditEntry.record(type, ACTOR, RESOURCE, previous, current, AuditContext.NONE, AT);

    assertThat(entry.getId()).isNotNull();
    assertThat(entry.getChangeType()).isEqualTo(type);
    assertThat(entry.getResourceType()).isEqualTo(resourceType);
    assertThat(entry.getResourceId()).isEqualTo(RESOURCE);
    assertThat(entry.getActorId()).isEqualTo(ACTOR.id());
    assertThat(entry.getActorEmail()).isEqualTo(ACTOR.email());
    assertThat(entry.getPreviousValue()).isEqualTo(previous);
    assertThat(entry.getNewValue()).isEqualTo(current);
    assertThat(entry.getOccurredAt()).isEqualTo(AT);
  }

  @Test
  @DisplayName("Una creación de producto no tiene valor anterior")
  void priceCreationHasNoPreviousValue() {
    AdminAuditEntry entry =
        AdminAuditEntry.record(
            AuditChangeType.PRODUCT_PRICE, ACTOR, RESOURCE, null, "9990 CLP", AuditContext.NONE, AT);

    assertThat(entry.getPreviousValue()).isNull();
  }

  @Test
  @DisplayName("El contexto permitido de cada tipo se conserva en la entrada")
  void keepsTheAllowedContext() {
    AdminAuditEntry stock =
        AdminAuditEntry.record(
            AuditChangeType.STOCK_ADJUSTMENT,
            ACTOR,
            RESOURCE,
            "3",
            "1",
            new AuditContext("LOSS", "Daño en bodega", null),
            AT);
    AdminAuditEntry order =
        AdminAuditEntry.record(
            AuditChangeType.ORDER_STATUS,
            ACTOR,
            RESOURCE,
            "PAID",
            "CANCELLED",
            new AuditContext(null, "Pedido del cliente", "sim_123"),
            AT);

    assertThat(stock.getReason()).isEqualTo("LOSS");
    assertThat(stock.getNote()).isEqualTo("Daño en bodega");
    assertThat(stock.getRefundReference()).isNull();
    assertThat(order.getReason()).isNull();
    assertThat(order.getNote()).isEqualTo("Pedido del cliente");
    assertThat(order.getRefundReference()).isEqualTo("sim_123");
  }

  @Test
  @DisplayName("Valor anterior igual al nuevo → IllegalArgumentException")
  void rejectsEqualValues() {
    assertThatThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS,
                    ACTOR,
                    RESOURCE,
                    "PAID",
                    "PAID",
                    AuditContext.NONE,
                    AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @CsvSource({"PRODUCT_STATUS", "STOCK_ADJUSTMENT", "ORDER_STATUS", "REVIEW_STATUS", "ACCOUNT_ROLE", "ACCOUNT_STATUS"})
  @DisplayName("Sin valor anterior solo se acepta en PRODUCT_PRICE y ORDER_SHIPMENT")
  void rejectsMissingPreviousValueOutsidePriceAndFirstShipment(AuditChangeType type) {
    assertThatThrownBy(
            () -> AdminAuditEntry.record(type, ACTOR, RESOURCE, null, "X", AuditContext.NONE, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("ORDER_SHIPMENT acepta valor anterior nulo al despachar por primera vez")
  void acceptsMissingPreviousValueOnFirstShipment() {
    AdminAuditEntry entry =
        AdminAuditEntry.record(
            AuditChangeType.ORDER_SHIPMENT,
            ACTOR,
            RESOURCE,
            null,
            "CHILEXPRESS 99123456789",
            AuditContext.NONE,
            AT);

    assertThat(entry.getPreviousValue()).isNull();
    assertThat(entry.getNewValue()).isEqualTo("CHILEXPRESS 99123456789");
  }

  @Test
  @DisplayName("El valor nuevo no puede estar en blanco ni superar 64 caracteres")
  void rejectsInvalidCurrentValue() {
    assertThatThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS, ACTOR, RESOURCE, "PAID", " ", AuditContext.NONE, AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS,
                    ACTOR,
                    RESOURCE,
                    "PAID",
                    "x".repeat(65),
                    AuditContext.NONE,
                    AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS,
                    ACTOR,
                    RESOURCE,
                    "PAID",
                    "x".repeat(64),
                    AuditContext.NONE,
                    AT)
                .getNewValue())
        .hasSize(64);
  }

  @Test
  @DisplayName("El motivo solo se acepta en STOCK_ADJUSTMENT")
  void rejectsReasonOutsideStockAdjustment() {
    AuditContext withReason = new AuditContext("LOSS", null, null);
    for (AuditChangeType type :
        new AuditChangeType[] {
          AuditChangeType.PRODUCT_PRICE,
          AuditChangeType.PRODUCT_STATUS,
          AuditChangeType.ORDER_STATUS,
          AuditChangeType.REVIEW_STATUS,
          AuditChangeType.ACCOUNT_ROLE,
          AuditChangeType.ACCOUNT_STATUS
        }) {
      assertThatThrownBy(() -> AdminAuditEntry.record(type, ACTOR, RESOURCE, "A", "B", withReason, AT))
          .as(type.name())
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  @DisplayName("La nota se acepta en REVIEW_STATUS y se rechaza en PRODUCT_*, ACCOUNT_*")
  void rejectsNoteOutsideStockOrderAndReview() {
    AuditContext withNote = new AuditContext(null, "nota", null);
    AdminAuditEntry reviewEntry =
        AdminAuditEntry.record(
            AuditChangeType.REVIEW_STATUS, ACTOR, RESOURCE, "VISIBLE", "HIDDEN", withNote, AT);
    assertThat(reviewEntry.getNote()).isEqualTo("nota");

    for (AuditChangeType type :
        new AuditChangeType[] {
          AuditChangeType.PRODUCT_PRICE,
          AuditChangeType.PRODUCT_STATUS,
          AuditChangeType.ACCOUNT_ROLE,
          AuditChangeType.ACCOUNT_STATUS
        }) {
      assertThatThrownBy(() -> AdminAuditEntry.record(type, ACTOR, RESOURCE, "A", "B", withNote, AT))
          .as(type.name())
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  @DisplayName("La referencia de reembolso solo se acepta en ORDER_STATUS y RETURN_STATUS")
  void rejectsRefundReferenceOutsideOrderStatus() {
    AuditContext withRefund = new AuditContext(null, null, "sim_1");
    AdminAuditEntry returnEntry =
        AdminAuditEntry.record(
            AuditChangeType.RETURN_STATUS, ACTOR, RESOURCE, "ACCEPTED", "REFUNDED", withRefund, AT);
    assertThat(returnEntry.getRefundReference()).isEqualTo("sim_1");

    for (AuditChangeType type :
        new AuditChangeType[] {
          AuditChangeType.PRODUCT_PRICE,
          AuditChangeType.PRODUCT_STATUS,
          AuditChangeType.STOCK_ADJUSTMENT,
          AuditChangeType.REVIEW_STATUS,
          AuditChangeType.ACCOUNT_ROLE,
          AuditChangeType.ACCOUNT_STATUS
        }) {
      assertThatThrownBy(
              () -> AdminAuditEntry.record(type, ACTOR, RESOURCE, "A", "B", withRefund, AT))
          .as(type.name())
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  @DisplayName("La nota no supera 500 caracteres y la referencia de reembolso 64")
  void rejectsOverlongNoteAndRefundReference() {
    assertThatThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.STOCK_ADJUSTMENT,
                    ACTOR,
                    RESOURCE,
                    "1",
                    "2",
                    new AuditContext("LOSS", "n".repeat(501), null),
                    AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS,
                    ACTOR,
                    RESOURCE,
                    "PAID",
                    "CANCELLED",
                    new AuditContext(null, null, "r".repeat(65)),
                    AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            AdminAuditEntry.record(
                    AuditChangeType.STOCK_ADJUSTMENT,
                    ACTOR,
                    RESOURCE,
                    "1",
                    "2",
                    new AuditContext("LOSS", "n".repeat(500), null),
                    AT)
                .getNote())
        .hasSize(500);
  }

  @Test
  @DisplayName("Tipo, autor, recurso o instante nulos → NullPointerException")
  void rejectsNullRequiredArguments() {
    assertThatNullPointerException()
        .isThrownBy(
            () -> AdminAuditEntry.record(null, ACTOR, RESOURCE, "A", "B", AuditContext.NONE, AT));
    assertThatNullPointerException()
        .isThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS, null, RESOURCE, "A", "B", AuditContext.NONE, AT));
    assertThatNullPointerException()
        .isThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS, ACTOR, null, "A", "B", AuditContext.NONE, AT));
    assertThatNullPointerException()
        .isThrownBy(
            () ->
                AdminAuditEntry.record(
                    AuditChangeType.ORDER_STATUS, ACTOR, RESOURCE, "A", "B", AuditContext.NONE, null));
  }

  @Test
  @DisplayName("AuditActor rechaza id nulo y correo en blanco o de más de 254 caracteres")
  void actorRejectsInvalidValues() {
    assertThatNullPointerException().isThrownBy(() -> new AuditActor(null, "a@b.c"));
    assertThatThrownBy(() -> new AuditActor(UUID.randomUUID(), " "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuditActor(UUID.randomUUID(), "a".repeat(255)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new AuditActor(UUID.randomUUID(), "a".repeat(254)).email()).hasSize(254);
  }
}

package com.mangateca.api.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Entrada de auditoría: quién cambió qué y cuándo. Se crea solo con {@link #record} y nunca se
 * modifica ni se borra; un objeto inválido no puede existir.
 */
@Entity
@Table(name = "admin_audit_entries")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAuditEntry implements Persistable<UUID> {

  /** Longitud máxima de un valor anterior o nuevo. */
  public static final int MAX_VALUE_LENGTH = 64;

  /** Longitud máxima de la nota. */
  public static final int MAX_NOTE_LENGTH = 500;

  /** Longitud máxima de la referencia de reembolso. */
  public static final int MAX_REFUND_REFERENCE_LENGTH = 64;

  @Id private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(name = "change_type", nullable = false, length = 20)
  private AuditChangeType changeType;

  @Column(name = "actor_id", nullable = false)
  private UUID actorId;

  @Column(name = "actor_email", nullable = false, length = AuditActor.MAX_EMAIL_LENGTH)
  private String actorEmail;

  @Enumerated(EnumType.STRING)
  @Column(name = "resource_type", nullable = false, length = 10)
  private AuditResourceType resourceType;

  @Column(name = "resource_id", nullable = false)
  private UUID resourceId;

  @Column(name = "previous_value", length = MAX_VALUE_LENGTH)
  private @Nullable String previousValue;

  @Column(name = "new_value", nullable = false, length = MAX_VALUE_LENGTH)
  private String newValue;

  @Column(length = 10)
  private @Nullable String reason;

  @Column(length = MAX_NOTE_LENGTH)
  private @Nullable String note;

  @Column(name = "refund_reference", length = MAX_REFUND_REFERENCE_LENGTH)
  private @Nullable String refundReference;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  /** Verdadero hasta que se inserta o se carga: evita el {@code SELECT} previo de {@code merge}. */
  @Transient
  @Getter(AccessLevel.NONE)
  private boolean newEntry = true;

  private AdminAuditEntry(
      AuditChangeType changeType,
      AuditActor actor,
      UUID resourceId,
      @Nullable String previousValue,
      String newValue,
      AuditContext context,
      Instant occurredAt) {
    this.id = UUID.randomUUID();
    this.changeType = changeType;
    this.actorId = actor.id();
    this.actorEmail = actor.email();
    this.resourceType = changeType.resourceType();
    this.resourceId = resourceId;
    this.previousValue = previousValue;
    this.newValue = newValue;
    this.reason = context.reason();
    this.note = context.note();
    this.refundReference = context.refundReference();
    this.occurredAt = occurredAt;
  }

  /**
   * Crea una entrada válida. {@code previous} solo puede ser nulo en {@link
   * AuditChangeType#PRODUCT_PRICE} (creación del producto) y nunca igual a {@code current}. El
   * motivo solo se admite en ajustes de stock, la nota en ajustes de stock y estados de orden, y la
   * referencia de reembolso en estados de orden.
   *
   * @throws IllegalArgumentException si alguna regla se incumple
   * @throws NullPointerException si falta el tipo, el autor, el recurso, el valor nuevo o el
   *     instante
   */
  public static AdminAuditEntry record(
      AuditChangeType type,
      AuditActor actor,
      UUID resourceId,
      @Nullable String previous,
      String current,
      AuditContext context,
      Instant occurredAt) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(resourceId, "resourceId");
    Objects.requireNonNull(current, "current");
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (current.isBlank() || current.length() > MAX_VALUE_LENGTH) {
      throw new IllegalArgumentException(
          "el valor nuevo no puede estar en blanco ni superar " + MAX_VALUE_LENGTH);
    }
    if (previous != null && previous.length() > MAX_VALUE_LENGTH) {
      throw new IllegalArgumentException("el valor anterior supera " + MAX_VALUE_LENGTH);
    }
    if (current.equals(previous)) {
      throw new IllegalArgumentException("el valor anterior y el nuevo no pueden ser iguales");
    }
    if (previous == null
        && type != AuditChangeType.PRODUCT_PRICE
        && type != AuditChangeType.ORDER_SHIPMENT) {
      throw new IllegalArgumentException(
          "solo un precio inicial o el primer despacho pueden no tener valor anterior");
    }
    validateContext(type, context);
    return new AdminAuditEntry(type, actor, resourceId, previous, current, context, occurredAt);
  }

  private static void validateContext(AuditChangeType type, AuditContext context) {
    if (context.reason() != null && type != AuditChangeType.STOCK_ADJUSTMENT) {
      throw new IllegalArgumentException("el motivo solo se admite en un ajuste de stock");
    }
    boolean noteAllowed =
        type == AuditChangeType.STOCK_ADJUSTMENT
            || type == AuditChangeType.ORDER_STATUS
            || type == AuditChangeType.RETURN_STATUS
            || type == AuditChangeType.REVIEW_STATUS;
    if (context.note() != null && !noteAllowed) {
      throw new IllegalArgumentException(
          "la nota solo se admite en un ajuste de stock, estado de orden/devolución o moderación de reseña");
    }
    if (context.note() != null && context.note().length() > MAX_NOTE_LENGTH) {
      throw new IllegalArgumentException("la nota supera los " + MAX_NOTE_LENGTH + " caracteres");
    }
    boolean refundAllowed =
        type == AuditChangeType.ORDER_STATUS || type == AuditChangeType.RETURN_STATUS;
    if (context.refundReference() != null && !refundAllowed) {
      throw new IllegalArgumentException(
          "la referencia de reembolso solo se admite en un estado de orden o devolución");
    }
    if (context.refundReference() != null
        && context.refundReference().length() > MAX_REFUND_REFERENCE_LENGTH) {
      throw new IllegalArgumentException(
          "la referencia de reembolso supera los " + MAX_REFUND_REFERENCE_LENGTH + " caracteres");
    }
  }

  @Override
  public boolean isNew() {
    return newEntry;
  }

  @PostPersist
  @PostLoad
  void markNotNew() {
    this.newEntry = false;
  }
}

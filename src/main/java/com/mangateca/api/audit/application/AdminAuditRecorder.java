package com.mangateca.api.audit.application;

import com.mangateca.api.audit.domain.AdminAuditEntry;
import com.mangateca.api.audit.domain.AdminAuditEntryRepository;
import com.mangateca.api.audit.domain.AuditActor;
import com.mangateca.api.audit.domain.AuditChangeType;
import com.mangateca.api.audit.domain.AuditContext;
import com.mangateca.api.catalog.ProductPriceChanged;
import com.mangateca.api.catalog.ProductStatusChanged;
import com.mangateca.api.identity.UserRoleChanged;
import com.mangateca.api.identity.UserStatusChanged;
import com.mangateca.api.inventory.StockAdjusted;
import com.mangateca.api.order.OrderShipmentRecorded;
import com.mangateca.api.order.OrderStatusChangedByAdmin;
import com.mangateca.api.order.ReturnStatusChangedByAdmin;
import com.mangateca.api.review.ReviewModerated;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registra una entrada por cada evento administrativo de los módulos productores.
 *
 * <p>Los oyentes son síncronos y exigen la transacción del cambio ({@code MANDATORY}): la entrada se
 * guarda con el cambio o el cambio se revierte (FR-007). No se registra el contenido de las
 * entradas en logs (FR-011).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class AdminAuditRecorder {

  private final AdminAuditEntryRepository entries;

  AdminAuditRecorder(AdminAuditEntryRepository entries) {
    this.entries = entries;
  }

  @EventListener
  void on(ProductPriceChanged event) {
    save(
        AuditChangeType.PRODUCT_PRICE,
        event.changedBy(),
        event.changedByEmail(),
        event.productId(),
        formatPrice(event.previousPrice(), event.currency()),
        formatPrice(event.newPrice(), event.currency()),
        AuditContext.NONE,
        event.occurredAt());
  }

  @EventListener
  void on(UserRoleChanged event) {
    save(
        AuditChangeType.ACCOUNT_ROLE,
        event.changedBy(),
        event.changedByEmail(),
        event.userId(),
        event.previous().name(),
        event.current().name(),
        AuditContext.NONE,
        event.occurredAt());
  }

  @EventListener
  void on(UserStatusChanged event) {
    save(
        AuditChangeType.ACCOUNT_STATUS,
        event.changedBy(),
        event.changedByEmail(),
        event.userId(),
        event.previous().name(),
        event.current().name(),
        AuditContext.NONE,
        event.occurredAt());
  }

  @EventListener
  void on(StockAdjusted event) {
    save(
        AuditChangeType.STOCK_ADJUSTMENT,
        event.changedBy(),
        event.changedByEmail(),
        event.productId(),
        String.valueOf(event.previousQuantity()),
        String.valueOf(event.newQuantity()),
        new AuditContext(event.reason(), event.note(), null),
        event.occurredAt());
  }

  @EventListener
  void on(OrderStatusChangedByAdmin event) {
    save(
        AuditChangeType.ORDER_STATUS,
        event.changedBy(),
        event.changedByEmail(),
        event.orderId(),
        event.previousStatus(),
        event.newStatus(),
        new AuditContext(null, event.note(), event.refundReference()),
        event.occurredAt());
  }

  @EventListener
  void on(OrderShipmentRecorded event) {
    save(
        AuditChangeType.ORDER_SHIPMENT,
        event.changedBy(),
        event.changedByEmail(),
        event.orderId(),
        event.previous(),
        event.current(),
        AuditContext.NONE,
        event.occurredAt());
  }

  @EventListener
  void on(ReturnStatusChangedByAdmin event) {
    save(
        AuditChangeType.RETURN_STATUS,
        event.changedBy(),
        event.changedByEmail(),
        event.orderId(),
        event.previousStatus(),
        event.newStatus(),
        new AuditContext(null, event.note(), event.refundReference()),
        event.occurredAt());
  }

  @EventListener
  void on(ProductStatusChanged event) {
    save(
        AuditChangeType.PRODUCT_STATUS,
        event.changedBy(),
        event.changedByEmail(),
        event.productId(),
        event.previousStatus(),
        event.newStatus(),
        AuditContext.NONE,
        event.occurredAt());
  }

  @EventListener
  void on(ReviewModerated event) {
    save(
        AuditChangeType.REVIEW_STATUS,
        event.moderatedBy(),
        event.moderatedByEmail(),
        event.reviewId(),
        event.previousStatus(),
        event.newStatus(),
        new AuditContext(null, event.reason(), null),
        event.occurredAt());
  }

  private static @Nullable String formatPrice(@Nullable BigDecimal amount, String currency) {
    return amount == null ? null : amount.toPlainString() + " " + currency;
  }

  private void save(
      AuditChangeType type,
      UUID actorId,
      String actorEmail,
      UUID resourceId,
      @Nullable String previous,
      String current,
      AuditContext context,
      Instant occurredAt) {
    entries.save(
        AdminAuditEntry.record(
            type,
            new AuditActor(actorId, actorEmail),
            resourceId,
            previous,
            current,
            context,
            occurredAt));
  }
}

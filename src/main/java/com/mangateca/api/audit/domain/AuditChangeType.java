package com.mangateca.api.audit.domain;

/** Tipo de cambio administrativo auditado. Cada tipo pertenece a un único tipo de recurso. */
public enum AuditChangeType {
  PRODUCT_PRICE(AuditResourceType.PRODUCT),
  PRODUCT_STATUS(AuditResourceType.PRODUCT),
  STOCK_ADJUSTMENT(AuditResourceType.PRODUCT),
  ORDER_STATUS(AuditResourceType.ORDER),
  ORDER_SHIPMENT(AuditResourceType.ORDER),
  RETURN_STATUS(AuditResourceType.ORDER),
  REVIEW_STATUS(AuditResourceType.REVIEW),
  ACCOUNT_ROLE(AuditResourceType.ACCOUNT),
  ACCOUNT_STATUS(AuditResourceType.ACCOUNT);

  private final AuditResourceType resourceType;

  AuditChangeType(AuditResourceType resourceType) {
    this.resourceType = resourceType;
  }

  public AuditResourceType resourceType() {
    return resourceType;
  }
}

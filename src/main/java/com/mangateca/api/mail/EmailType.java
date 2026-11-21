package com.mangateca.api.mail;

import java.util.Locale;

/** Tipo de correo; su nombre en minúsculas es la etiqueta {@code type} de las métricas (sin PII, dimensión finita). */
public enum EmailType {
  PASSWORD_RECOVERY,
  PASSWORD_CHANGED,
  RESTOCK_ALERT,
  ORDER_SHIPPED,
  NEWSLETTER_CONFIRMATION,
  RETURN_ACCEPTED,
  RETURN_REJECTED,
  RETURN_REFUNDED;

  /** Etiqueta de métrica: {@code password_recovery}, {@code password_changed}, {@code restock_alert}, {@code order_shipped}, {@code newsletter_confirmation}, {@code return_accepted}, {@code return_rejected}, {@code return_refunded}. */
  public String metricTag() {
    return name().toLowerCase(Locale.ROOT);
  }
}

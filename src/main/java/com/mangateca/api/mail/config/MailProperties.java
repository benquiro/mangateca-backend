package com.mangateca.api.mail.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Propiedades {@code mangateca.mail.*}: remitente obligatorio de todo correo (FR-025, research R8). */
@ConfigurationProperties("mangateca.mail")
public record MailProperties(String from) {

  public MailProperties {
    if (from == null || from.isBlank()) {
      throw new IllegalArgumentException("mangateca.mail.from no está configurado");
    }
  }
}

package com.mangateca.api.mail;

/**
 * Correo a enviar. No se persiste: solo vive hasta el envío. {@link #toString()} oculta el destinatario
 * (FR-018, FR-024).
 */
public record OutgoingEmail(
    EmailType type, String to, String subject, String textBody, String htmlBody) {

  public OutgoingEmail {
    if (type == null) {
      throw new IllegalArgumentException("type es obligatorio");
    }
    requireNotBlank(to, "to");
    requireNotBlank(subject, "subject");
    requireNotBlank(textBody, "textBody");
    requireNotBlank(htmlBody, "htmlBody");
  }

  private static void requireNotBlank(String value, String name) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(name + " no puede estar vacío");
    }
  }

  @Override
  public String toString() {
    return "OutgoingEmail[type=" + type + ", to=****]";
  }
}

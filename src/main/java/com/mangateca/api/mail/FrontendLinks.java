package com.mangateca.api.mail;

import java.net.URI;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Enlaces absolutos al frontend que el backend incluye en sus correos (contracts/emails.md, research R9). Cambiar
 * una ruta es un cambio de contrato con el frontend.
 */
@Component
public class FrontendLinks {

  private final String baseUrl;

  public FrontendLinks(@Value("${mangateca.frontend.base-url:}") String baseUrl) {
    this.baseUrl = normalize(baseUrl);
  }

  /** {@code {base}/reset-password#token={token}}: el token va en el fragmento, nunca llega al servidor web. */
  public String resetPassword(String token) {
    return baseUrl + "/reset-password#token=" + token;
  }

  /** {@code {base}/newsletter/confirm#token={token}}: el token va en el fragmento (feature 034, R14). */
  public String newsletterConfirmation(String token) {
    return baseUrl + "/newsletter/confirm#token=" + token;
  }

  /** {@code {base}/newsletter/unsubscribe#token={token}}: el token va en el fragmento (feature 034, R14). */
  public String newsletterUnsubscribe(String token) {
    return baseUrl + "/newsletter/unsubscribe#token=" + token;
  }

  /** {@code {base}/products/{id}}. */
  public String product(UUID productId) {
    return baseUrl + "/products/" + productId;
  }

  /** {@code {base}/account/notifications}: preferencia de correos, sin tokens en la URL. */
  public String notificationPreferences() {
    return baseUrl + "/account/notifications";
  }

  private static String normalize(String value) {
    String trimmed = value == null ? "" : value.trim();
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException e) {
      throw invalid();
    }
    boolean absolute =
        uri.getScheme() != null
            && (uri.getScheme().equals("http") || uri.getScheme().equals("https"))
            && uri.getHost() != null;
    if (!absolute) {
      throw invalid();
    }
    return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
  }

  private static IllegalArgumentException invalid() {
    return new IllegalArgumentException(
        "mangateca.frontend.base-url no está configurada o no es una URL absoluta http(s)");
  }
}

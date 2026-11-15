package com.mangateca.api.identity.application.password;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.FrontendLinks;
import com.mangateca.api.mail.OutgoingEmail;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Plantillas de los correos de recuperación de cuenta (contracts/emails.md, research R15): texto plano y HTML
 * mínimo, en español, con los valores interpolados escapados para HTML.
 */
@Component
class RecoveryEmails {

  private static final DateTimeFormatter CHANGED_AT =
      DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm").withZone(ZoneId.of("America/Santiago"));

  private final FrontendLinks links;

  RecoveryEmails(FrontendLinks links) {
    this.links = links;
  }

  /** Correo con el enlace de restablecimiento (FR-006); el token solo viaja en este mensaje. */
  OutgoingEmail passwordRecovery(String to, String token) {
    String link = links.resetPassword(token);
    String text =
        """
        Hola,

        Recibimos una solicitud para restablecer la contraseña de tu cuenta de Mangateca.
        Abre este enlace para elegir una contraseña nueva:

        %s

        El enlace es válido durante 30 minutos y es de un solo uso.

        Si no lo pediste, ignora este mensaje: tu contraseña no cambiará.
        """
            .formatted(link);
    String html =
        """
        <p>Hola,</p>
        <p>Recibimos una solicitud para restablecer la contraseña de tu cuenta de Mangateca.
        Abre este enlace para elegir una contraseña nueva:</p>
        <p><a href="%s">Restablecer mi contraseña</a></p>
        <p>El enlace es válido durante 30 minutos y es de un solo uso.</p>
        <p>Si no lo pediste, ignora este mensaje: tu contraseña no cambiará.</p>
        """
            .formatted(HtmlUtils.htmlEscape(link));
    return new OutgoingEmail(
        EmailType.PASSWORD_RECOVERY, to, "Recupera el acceso a tu cuenta de Mangateca", text, html);
  }

  /** Aviso de contraseña cambiada (FR-020): sin enlaces ni tokens, y con el instante en America/Santiago. */
  OutgoingEmail passwordChanged(String to, Instant changedAt) {
    String when = CHANGED_AT.format(changedAt);
    String text =
        """
        Hola,

        La contraseña de tu cuenta de Mangateca cambió el %s (hora de Chile).
        Por seguridad, se cerraron todas tus sesiones abiertas.

        Si no fuiste tú, solicita una recuperación desde "Olvidé mi contraseña" y contacta con soporte.
        """
            .formatted(when);
    String html =
        """
        <p>Hola,</p>
        <p>La contraseña de tu cuenta de Mangateca cambió el <strong>%s</strong> (hora de Chile).
        Por seguridad, se cerraron todas tus sesiones abiertas.</p>
        <p>Si no fuiste tú, solicita una recuperación desde «Olvidé mi contraseña» y contacta con soporte.</p>
        """
            .formatted(HtmlUtils.htmlEscape(when));
    return new OutgoingEmail(
        EmailType.PASSWORD_CHANGED, to, "Tu contraseña de Mangateca ha cambiado", text, html);
  }
}

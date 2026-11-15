package com.mangateca.api.identity.application.password;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.FrontendLinks;
import com.mangateca.api.mail.OutgoingEmail;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** contracts/emails.md: plantillas de recuperación de contraseña (FR-006) y de contraseña cambiada (FR-020). */
class RecoveryEmailsTests {

  private static final String TOKEN = "abc-DEF_123abc-DEF_123abc-DEF_123abc-DEF_1";
  private final RecoveryEmails emails = new RecoveryEmails(new FrontendLinks("http://frontend.test/"));

  @Test
  @DisplayName("Recuperación: asunto, tipo y destinatario")
  void recoverySubjectTypeAndRecipient() {
    OutgoingEmail email = emails.passwordRecovery("ana@mangateca.test", TOKEN);

    assertThat(email.type()).isEqualTo(EmailType.PASSWORD_RECOVERY);
    assertThat(email.to()).isEqualTo("ana@mangateca.test");
    assertThat(email.subject()).isEqualTo("Recupera el acceso a tu cuenta de Mangateca");
  }

  @Test
  @DisplayName("Recuperación: el enlace lleva el token en el fragmento, en texto y en HTML")
  void recoveryLinkCarriesTheTokenInTheFragment() {
    OutgoingEmail email = emails.passwordRecovery("ana@mangateca.test", TOKEN);
    String link = "http://frontend.test/reset-password#token=" + TOKEN;

    assertThat(email.textBody()).contains(link);
    assertThat(email.htmlBody()).contains("href=\"" + link + "\"");
  }

  @Test
  @DisplayName("Recuperación: indica 30 minutos, un solo uso e ignorar el mensaje si no lo pediste")
  void recoveryExplainsValidityAndIgnoring() {
    OutgoingEmail email = emails.passwordRecovery("ana@mangateca.test", TOKEN);

    for (String body : new String[] {email.textBody(), email.htmlBody()}) {
      assertThat(body).contains("30 minutos").contains("un solo uso").contains("ignora este mensaje");
    }
  }

  @Test
  @DisplayName("Recuperación: los valores se escapan en HTML")
  void recoveryEscapesHtml() {
    OutgoingEmail email = emails.passwordRecovery("ana@mangateca.test", "a\"><script>x</script>");

    assertThat(email.htmlBody()).doesNotContain("<script>").contains("&lt;script&gt;");
  }

  @Test
  @DisplayName("Contraseña cambiada: asunto, tipo y destinatario")
  void changedSubjectTypeAndRecipient() {
    OutgoingEmail email = emails.passwordChanged("ana@mangateca.test", Instant.parse("2026-11-14T15:30:00Z"));

    assertThat(email.type()).isEqualTo(EmailType.PASSWORD_CHANGED);
    assertThat(email.to()).isEqualTo("ana@mangateca.test");
    assertThat(email.subject()).isEqualTo("Tu contraseña de Mangateca ha cambiado");
  }

  @Test
  @DisplayName("Contraseña cambiada: instante en America/Santiago con dd-MM-yyyy HH:mm")
  void changedShowsTheInstantInSantiago() {
    // 15:30Z en noviembre es verano en Chile (UTC-3): 12:30.
    OutgoingEmail email = emails.passwordChanged("ana@mangateca.test", Instant.parse("2026-11-14T15:30:00Z"));

    assertThat(email.textBody()).contains("14-11-2026 12:30");
    assertThat(email.htmlBody()).contains("14-11-2026 12:30");
  }

  @Test
  @DisplayName("Contraseña cambiada: menciona que se cerraron todas las sesiones y qué hacer si no fue el titular")
  void changedMentionsSessionsAndWhatToDo() {
    OutgoingEmail email = emails.passwordChanged("ana@mangateca.test", Instant.parse("2026-11-14T15:30:00Z"));

    for (String body : new String[] {email.textBody(), email.htmlBody()}) {
      assertThat(body)
          .contains("cerraron todas tus sesiones")
          .contains("Olvidé mi contraseña")
          .contains("soporte");
    }
  }

  @Test
  @DisplayName("FR-020: la contraseña cambiada no contiene enlaces ni tokens")
  void changedHasNoLinksOrTokens() {
    OutgoingEmail email = emails.passwordChanged("ana@mangateca.test", Instant.parse("2026-11-14T15:30:00Z"));

    for (String body : new String[] {email.textBody(), email.htmlBody()}) {
      assertThat(body).doesNotContain("http").doesNotContain("reset-password").doesNotContain("token");
    }
  }
}

package com.mangateca.api.wishlist.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.FrontendLinks;
import com.mangateca.api.mail.OutgoingEmail;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** contracts/emails.md «RESTOCK_ALERT»: contenido del correo de reposición (FR-026, FR-027, FR-030). */
class RestockEmailsTests {

  private static final UUID PRODUCT = UUID.fromString("11111111-2222-3333-4444-555555555555");
  private final RestockEmails emails = new RestockEmails(new FrontendLinks("http://frontend.test"));

  @Test
  @DisplayName("Asunto «{título} vuelve a estar disponible», tipo y destinatario")
  void subjectTypeAndRecipient() {
    OutgoingEmail email = emails.restockAlert("ana@mangateca.test", PRODUCT, "Saga, Vol. 2");

    assertThat(email.type()).isEqualTo(EmailType.RESTOCK_ALERT);
    assertThat(email.to()).isEqualTo("ana@mangateca.test");
    assertThat(email.subject()).isEqualTo("Saga, Vol. 2 vuelve a estar disponible");
  }

  @Test
  @DisplayName("Enlaza la página del producto y la preferencia de correos, sin tokens")
  void linksToTheProductAndThePreference() {
    OutgoingEmail email = emails.restockAlert("ana@mangateca.test", PRODUCT, "Saga, Vol. 2");

    for (String body : new String[] {email.textBody(), email.htmlBody()}) {
      assertThat(body)
          .contains("http://frontend.test/products/" + PRODUCT)
          .contains("http://frontend.test/account/notifications")
          .doesNotContain("token");
    }
  }

  @Test
  @DisplayName("FR-027: no menciona precio ni unidades en stock")
  void hasNoPriceOrStock() {
    OutgoingEmail email = emails.restockAlert("ana@mangateca.test", PRODUCT, "Saga, Vol. 2");

    for (String body : new String[] {email.textBody(), email.htmlBody()}) {
      assertThat(body.toLowerCase()).doesNotContain("precio").doesNotContain("unidades").doesNotContain("$");
    }
  }

  @Test
  @DisplayName("El título se escapa en el HTML")
  void escapesTheTitleInHtml() {
    OutgoingEmail email = emails.restockAlert("ana@mangateca.test", PRODUCT, "<b>Evil</b> & Co");

    assertThat(email.htmlBody()).contains("&lt;b&gt;Evil&lt;/b&gt; &amp; Co").doesNotContain("<b>Evil");
    assertThat(email.textBody()).contains("<b>Evil</b> & Co");
  }
}

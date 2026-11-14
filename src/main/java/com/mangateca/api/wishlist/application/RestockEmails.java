package com.mangateca.api.wishlist.application;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.FrontendLinks;
import com.mangateca.api.mail.OutgoingEmail;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Plantilla del correo de aviso de reposición (contracts/emails.md «RESTOCK_ALERT», research R15): título del
 * producto y dos enlaces (producto y preferencia de correos). Nunca precio ni unidades en stock (FR-027) ni tokens.
 */
@Component
class RestockEmails {

	private final FrontendLinks links;

	RestockEmails(FrontendLinks links) {
		this.links = links;
	}

	OutgoingEmail restockAlert(String to, UUID productId, String title) {
		String productLink = this.links.product(productId);
		String preferencesLink = this.links.notificationPreferences();
		String text = """
				Hola,

				"%s" vuelve a estar disponible en Mangateca.
				Míralo aquí: %s

				Recibes este correo porque lo tienes en tu lista de deseos. Si no quieres recibir más avisos por
				correo, desactívalos aquí: %s
				""".formatted(title, productLink, preferencesLink);
		String html = """
				<p>Hola,</p>
				<p><strong>%s</strong> vuelve a estar disponible en Mangateca.</p>
				<p><a href="%s">Ver el producto</a></p>
				<p>Recibes este correo porque lo tienes en tu lista de deseos. Si no quieres recibir más avisos por
				correo, <a href="%s">desactívalos aquí</a>.</p>
				""".formatted(HtmlUtils.htmlEscape(title), HtmlUtils.htmlEscape(productLink),
				HtmlUtils.htmlEscape(preferencesLink));
		return new OutgoingEmail(EmailType.RESTOCK_ALERT, to, title + " vuelve a estar disponible", text, html);
	}

}

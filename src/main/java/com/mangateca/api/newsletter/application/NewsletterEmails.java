package com.mangateca.api.newsletter.application;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.FrontendLinks;
import com.mangateca.api.mail.OutgoingEmail;

/**
 * Plantilla del correo de confirmación del boletín (feature 034, research R14): texto plano y HTML mínimo, en español,
 * con los enlaces escapados para HTML. Las credenciales viajan solo en este mensaje.
 */
@Component
class NewsletterEmails {

	private final FrontendLinks links;

	NewsletterEmails(FrontendLinks links) {
		this.links = links;
	}

	OutgoingEmail confirmation(String to, String confirmationToken, String unsubscribeToken) {
		String confirm = this.links.newsletterConfirmation(confirmationToken);
		String unsubscribe = this.links.newsletterUnsubscribe(unsubscribeToken);
		String text = """
				Hola,

				Recibimos una solicitud para suscribir este correo al boletín de Mangateca.
				Confirma tu suscripción abriendo este enlace:

				%s

				El enlace es válido durante 7 días.

				Si no fuiste tú, ignora este mensaje. Si ya no quieres recibir el boletín, puedes darte de baja aquí:

				%s
				""".formatted(confirm, unsubscribe);
		String html = """
				<p>Hola,</p>
				<p>Recibimos una solicitud para suscribir este correo al boletín de Mangateca.
				Confirma tu suscripción abriendo este enlace:</p>
				<p><a href="%s">Confirmar mi suscripción</a></p>
				<p>El enlace es válido durante 7 días.</p>
				<p>Si no fuiste tú, ignora este mensaje. Si ya no quieres recibir el boletín, puedes
				<a href="%s">darte de baja aquí</a>.</p>
				""".formatted(HtmlUtils.htmlEscape(confirm), HtmlUtils.htmlEscape(unsubscribe));
		return new OutgoingEmail(EmailType.NEWSLETTER_CONFIRMATION, to, "Confirma tu suscripción al boletín de Mangateca",
				text, html);
	}

}

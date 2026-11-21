package com.mangateca.api.order.application.returns;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.OutgoingEmail;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.ReturnRequest;
import java.text.NumberFormat;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Correos al cliente cuando el administrador acepta, rechaza o reembolsa su solicitud de devolución: texto plano y HTML
 * mínimo en español, con los valores interpolados escapados para HTML. No incluyen datos de pago ni del administrador.
 */
@Component
class ReturnEmails {

	private static final Locale CHILE = Locale.of("es", "CL");

	OutgoingEmail accepted(Order order, ReturnRequest request) {
		String reference = reference(order);
		String text = """
				Hola,
				Aceptamos tu solicitud de devolución del pedido %s.
				Queda a la espera de recibir los productos; cuando lleguen y los revisemos te enviaremos otro correo con el reembolso.
				Gracias por comprar en Mangateca.
				""".formatted(reference);
		String html = """
				<p>Hola,</p>
				<p>Aceptamos tu solicitud de devolución del pedido %s.</p>
				<p>Queda a la espera de recibir los productos; cuando lleguen y los revisemos te enviaremos otro correo con el reembolso.</p>
				<p>Gracias por comprar en Mangateca.</p>
				""".formatted(HtmlUtils.htmlEscape(reference));
		return new OutgoingEmail(EmailType.RETURN_ACCEPTED, order.getCustomerEmail(),
				"Aceptamos tu solicitud de devolución", text, html);
	}

	OutgoingEmail rejected(Order order, ReturnRequest request) {
		String reference = reference(order);
		String reason = request.getAdminComment() == null ? "" : request.getAdminComment().strip();
		String text = """
				Hola,
				No pudimos aceptar tu solicitud de devolución del pedido %s.
				Motivo: %s
				Si tienes dudas, escríbenos desde el formulario de contacto.
				""".formatted(reference, reason);
		String html = """
				<p>Hola,</p>
				<p>No pudimos aceptar tu solicitud de devolución del pedido %s.</p>
				<p>Motivo: %s</p>
				<p>Si tienes dudas, escríbenos desde el formulario de contacto.</p>
				""".formatted(HtmlUtils.htmlEscape(reference), HtmlUtils.htmlEscape(reason));
		return new OutgoingEmail(EmailType.RETURN_REJECTED, order.getCustomerEmail(),
				"No pudimos aceptar tu solicitud de devolución", text, html);
	}

	OutgoingEmail refunded(Order order, ReturnRequest request) {
		String reference = reference(order);
		String amount = "$" + NumberFormat.getIntegerInstance(CHILE).format(request.getRefundAmount().clpValue());
		String text = """
				Hola,
				Recibimos tu devolución del pedido %s y reembolsamos %s.
				El abono puede tardar unos días en verse reflejado según tu medio de pago.
				Gracias por comprar en Mangateca.
				""".formatted(reference, amount);
		String html = """
				<p>Hola,</p>
				<p>Recibimos tu devolución del pedido %s y reembolsamos %s.</p>
				<p>El abono puede tardar unos días en verse reflejado según tu medio de pago.</p>
				<p>Gracias por comprar en Mangateca.</p>
				""".formatted(HtmlUtils.htmlEscape(reference), HtmlUtils.htmlEscape(amount));
		return new OutgoingEmail(EmailType.RETURN_REFUNDED, order.getCustomerEmail(), "Reembolsamos tu devolución",
				text, html);
	}

	private static String reference(Order order) {
		return order.getId().toString();
	}

}

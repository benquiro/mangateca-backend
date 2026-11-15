package com.mangateca.api.order.application.admin;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.OutgoingEmail;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.Shipment;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Plantilla del correo de orden enviada (contracts/emails.md, FR-018): texto plano y HTML mínimo en español con los
 * valores interpolados escapados para HTML.
 */
@Component
class ShipmentEmails {

	private static final String SUBJECT = "Tu pedido de Mangateca va en camino";

	OutgoingEmail shipped(Order order) {
		Shipment shipment = Objects.requireNonNull(order.getShipment(),
				"la orden debe tener despacho para construir el correo");
		String orderId = order.getId().toString();
		String carrierName = shipment.getCarrier().displayName();
		String trackingNumber = shipment.getTrackingNumber();
		String trackingUrl = shipment.trackingUrl();

		String text = """
				Hola,

				Tu pedido %s salió de nuestra bodega.

				Transportista: %s
				Número de seguimiento: %s

				Sigue tu envío aquí:
				%s

				Gracias por comprar en Mangateca.
				""".formatted(orderId, carrierName, trackingNumber, trackingUrl);

		String html = """
				<p>Hola,</p>
				<p>Tu pedido %s salió de nuestra bodega.</p>
				<p>Transportista: %s<br>
				Número de seguimiento: %s</p>
				<p><a href="%s">Seguir mi envío</a></p>
				<p>Gracias por comprar en Mangateca.</p>
				""".formatted(HtmlUtils.htmlEscape(orderId), HtmlUtils.htmlEscape(carrierName),
				HtmlUtils.htmlEscape(trackingNumber), HtmlUtils.htmlEscape(trackingUrl));

		return new OutgoingEmail(EmailType.ORDER_SHIPPED, order.getCustomerEmail(), SUBJECT, text, html);
	}

}

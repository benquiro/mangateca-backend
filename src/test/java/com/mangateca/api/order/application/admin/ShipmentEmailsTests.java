package com.mangateca.api.order.application.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.mail.EmailType;
import com.mangateca.api.mail.OutgoingEmail;
import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.Shipment;
import com.mangateca.api.order.domain.ShippingAddress;
import com.mangateca.api.order.domain.TrackingNumber;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Unitarios de la plantilla {@link ShipmentEmails} (T028, FR-018, contracts/emails.md). */
class ShipmentEmailsTests {

	private static final Instant T0 = Instant.parse("2026-11-14T10:00:00Z");

	private final ShipmentEmails emails = new ShipmentEmails();

	@Test
	@DisplayName("Arma correo ORDER_SHIPPED al cliente con asunto, texto, enlace HTML y valores escapados")
	void buildsShippedEmailWithPlainTextAndEscapedHtml() {
		Order order = Order.place(UUID.randomUUID(), UUID.randomUUID(), "compradora@example.com",
				new ShippingAddress("Ana Pérez", "Av. Providencia 123", null, "Providencia", "RM", "+56911112222"),
				List.of(OrderLine.of(UUID.randomUUID(), "Manga 1", new BigDecimal("9990"), 1)),
				new BigDecimal("3990"), T0);
		order.markPaid(T0.plusSeconds(20));
		Shipment shipment = Shipment.of(Carrier.CORREOS_CHILE, new TrackingNumber("CC-998877"), T0.plusSeconds(30));
		order.ship(new AdminActor(UUID.randomUUID(), "admin@example.com"), shipment, null, T0.plusSeconds(30));

		OutgoingEmail email = this.emails.shipped(order);
		String expectedUrl = Carrier.CORREOS_CHILE.trackingUrl(new TrackingNumber("CC-998877"));

		assertThat(email.type()).isEqualTo(EmailType.ORDER_SHIPPED);
		assertThat(EmailType.ORDER_SHIPPED.metricTag()).isEqualTo("order_shipped");
		assertThat(email.to()).isEqualTo("compradora@example.com");
		assertThat(email.subject()).isEqualTo("Tu pedido de Mangateca va en camino");
		assertThat(email.textBody())
			.contains(order.getId().toString())
			.contains("Correos de Chile")
			.contains("CC-998877")
			.contains(expectedUrl);
		assertThat(email.htmlBody())
			.contains("<a href=\"" + expectedUrl.replace("&", "&amp;") + "\">Seguir mi envío</a>")
			.contains(order.getId().toString())
			.contains("Correos de Chile")
			.contains("CC-998877");
	}

}

package com.mangateca.api.wishlist.application;

import com.mangateca.api.identity.CustomerEmails;
import com.mangateca.api.mail.EmailSender;
import com.mangateca.api.wishlist.domain.RestockEmailLogRepository;
import com.mangateca.api.wishlist.domain.RestockEmailPreferenceRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Decide a quién se envía el correo de reposición (feature 012, FR-026 a FR-031, research R13): descarta a quien
 * desactivó la preferencia, a las cuentas no habilitadas y a quien ya recibió uno de ese producto en las últimas 24 h
 * (sentencia atómica), y entrega el envío a {@link EmailSender}, que lo hace tras el commit. Los logs llevan el ID del
 * producto y el número de correos, nunca clientes ni direcciones.
 */
@Component
class RestockEmailNotifier {

	private static final Logger log = LoggerFactory.getLogger(RestockEmailNotifier.class);

	private final RestockEmailPreferenceRepository preferences;

	private final CustomerEmails customerEmails;

	private final RestockEmailLogRepository emailLog;

	private final RestockEmails templates;

	private final EmailSender emailSender;

	RestockEmailNotifier(RestockEmailPreferenceRepository preferences, CustomerEmails customerEmails,
			RestockEmailLogRepository emailLog, RestockEmails templates, EmailSender emailSender) {
		this.preferences = preferences;
		this.customerEmails = customerEmails;
		this.emailLog = emailLog;
		this.templates = templates;
		this.emailSender = emailSender;
	}

	/** {@code customerIds}: clientes con aviso nuevo; {@code occurredAt}: instante de la reposición (ventana de 24 h). */
	void sendRestockEmails(UUID productId, String title, Collection<UUID> customerIds, Instant occurredAt) {
		if (customerIds.isEmpty()) {
			return;
		}
		Set<UUID> disabled = new HashSet<>(this.preferences.findDisabledAmong(customerIds));
		List<UUID> candidates = customerIds.stream().filter(id -> !disabled.contains(id)).toList();
		Map<UUID, String> addresses = this.customerEmails.findEnabled(candidates);
		List<UUID> recipients = this.emailLog.claim(productId, addresses.keySet(), occurredAt);
		for (UUID customerId : recipients) {
			this.emailSender.send(this.templates.restockAlert(addresses.get(customerId), productId, title));
		}
		log.info("Producto {} repuesto: {} correos de aviso encolados", productId, recipients.size());
	}

}

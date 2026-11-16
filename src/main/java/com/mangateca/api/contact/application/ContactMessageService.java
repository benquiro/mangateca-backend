package com.mangateca.api.contact.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.contact.domain.ContactMessage;
import com.mangateca.api.contact.domain.ContactMessageRepository;

/** Envío anónimo del formulario de contacto y retención de los mensajes (feature 034, US10, research R15). */
@Service
public class ContactMessageService {

	/** Meses que se conserva un mensaje desde su creación (FR-028a). */
	static final int RETENTION_MONTHS = 24;

	private final ContactMessageRepository repository;

	private final Clock clock;

	ContactMessageService(ContactMessageRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/** Registra el mensaje como {@code PENDING}; {@link IllegalArgumentException} si algún campo no es válido. */
	@Transactional
	public ContactMessage send(String name, String email, String subject, String message) {
		return this.repository.save(ContactMessage.receive(name, email, subject, message, this.clock.instant()));
	}

	/** Borra los mensajes de más de 24 meses, atendidos o no (limpieza diaria, FR-028a). */
	@Transactional
	public int purgeExpired() {
		Instant cutoff = this.clock.instant().atZone(ZoneOffset.UTC).minusMonths(RETENTION_MONTHS).toInstant();
		return this.repository.deleteCreatedBefore(cutoff);
	}

}

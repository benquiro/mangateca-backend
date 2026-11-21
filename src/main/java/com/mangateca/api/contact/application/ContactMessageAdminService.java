package com.mangateca.api.contact.application;

import java.time.Clock;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.contact.domain.ContactMessage;
import com.mangateca.api.contact.domain.ContactMessageRepository;
import com.mangateca.api.contact.domain.ContactMessageStatus;
import com.mangateca.api.contact.domain.ContactSubject;

/** Bandeja de administración del formulario de contacto: listado, detalle y atención de mensajes. */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class ContactMessageAdminService {

	private final ContactMessageRepository repository;

	private final Clock clock;

	ContactMessageAdminService(ContactMessageRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/** Mensajes del estado y motivo indicados (o de todos), el más reciente primero. */
	@Transactional(readOnly = true)
	public Page<ContactMessage> list(@Nullable ContactMessageStatus status, @Nullable ContactSubject subject,
			Pageable pageable) {
		if (status != null && subject != null) {
			return this.repository.findByStatusAndSubjectOrderByCreatedAtDescIdAsc(status, subject, pageable);
		}
		if (status != null) {
			return this.repository.findByStatusOrderByCreatedAtDescIdAsc(status, pageable);
		}
		if (subject != null) {
			return this.repository.findBySubjectOrderByCreatedAtDescIdAsc(subject, pageable);
		}
		return this.repository.findAllByOrderByCreatedAtDescIdAsc(pageable);
	}

	@Transactional(readOnly = true)
	public ContactMessage get(UUID id) {
		return this.repository.findById(id).orElseThrow(ContactMessageNotFoundException::new);
	}

	/** {@code HANDLED → PENDING}; repetirlo no cambia nada. */
	@Transactional
	public ContactMessage reopen(UUID id) {
		ContactMessage message = this.repository.findByIdForUpdate(id).orElseThrow(ContactMessageNotFoundException::new);
		message.reopen();
		return message;
	}

	/** {@code PENDING → HANDLED}; repetirlo no cambia nada. */
	@Transactional
	public ContactMessage markHandled(UUID id) {
		ContactMessage message = this.repository.findByIdForUpdate(id).orElseThrow(ContactMessageNotFoundException::new);
		message.markHandled(this.clock.instant());
		return message;
	}

}

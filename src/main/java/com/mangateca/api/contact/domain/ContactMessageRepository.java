package com.mangateca.api.contact.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContactMessageRepository extends JpaRepository<ContactMessage, UUID> {

	/** Todos los mensajes, el más reciente primero; el identificador desempata para que la paginación sea estable. */
	Page<ContactMessage> findAllByOrderByCreatedAtDescIdAsc(Pageable pageable);

	/** Los mensajes de un estado, el más reciente primero. */
	Page<ContactMessage> findByStatusOrderByCreatedAtDescIdAsc(ContactMessageStatus status, Pageable pageable);

	/** Los mensajes de un motivo, el más reciente primero. */
	Page<ContactMessage> findBySubjectOrderByCreatedAtDescIdAsc(ContactSubject subject, Pageable pageable);

	/** Los mensajes de un estado y un motivo, el más reciente primero. */
	Page<ContactMessage> findByStatusAndSubjectOrderByCreatedAtDescIdAsc(ContactMessageStatus status,
			ContactSubject subject, Pageable pageable);

	/** Fila bloqueada: serializa dos atenciones simultáneas del mismo mensaje. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from ContactMessage m where m.id = :id")
	Optional<ContactMessage> findByIdForUpdate(@Param("id") UUID id);

	/** Borra los mensajes creados antes de {@code cutoff} (FR-028a). */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from ContactMessage m where m.createdAt < :cutoff")
	int deleteCreatedBefore(@Param("cutoff") Instant cutoff);

}

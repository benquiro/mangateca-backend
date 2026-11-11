package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * Cambio de estado inmutable de una orden; {@code sequence} ordena el historial (FR-017 de la 007). Los cambios de un
 * administrador llevan su ID, su correo y una nota opcional; los del cliente y del sistema, y los anteriores a la 008,
 * tienen los tres campos nulos (FR-014).
 */
@Entity
@Table(name = "order_status_changes")
@Getter
public class OrderStatusChange {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	@Getter(AccessLevel.NONE)
	private Order order;

	@Column(nullable = false)
	private int sequence;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private OrderStatus status;

	@Enumerated(EnumType.STRING)
	@Column(name = "cancellation_reason", length = 10)
	private @Nullable CancellationReason cancellationReason;

	@Column(name = "changed_at", nullable = false)
	private Instant changedAt;

	@Column(name = "admin_id")
	private @Nullable UUID adminId;

	@Column(name = "admin_email", length = AdminActor.MAX_EMAIL_LENGTH)
	private @Nullable String adminEmail;

	/** Solo con {@code adminId}; ya recortada (1–500). */
	@Column(length = StatusNote.MAX_LENGTH)
	private @Nullable String note;

	protected OrderStatusChange() {
		// JPA
	}

	private OrderStatusChange(Order order, int sequence, OrderStatus status,
			@Nullable CancellationReason cancellationReason, Instant changedAt, @Nullable AdminActor by,
			@Nullable StatusNote note) {
		this.id = UUID.randomUUID();
		this.order = order;
		this.sequence = sequence;
		this.status = status;
		this.cancellationReason = cancellationReason;
		this.changedAt = changedAt;
		this.adminId = by == null ? null : by.id();
		this.adminEmail = by == null ? null : by.email();
		this.note = note == null ? null : note.value();
	}

	/** Cambio del cliente o del sistema: sin autor ni nota. */
	static OrderStatusChange of(Order order, int sequence, OrderStatus status,
			@Nullable CancellationReason cancellationReason, Instant changedAt) {
		return new OrderStatusChange(order, sequence, status, cancellationReason, changedAt, null, null);
	}

	/** Cambio de un administrador, con nota opcional. */
	static OrderStatusChange byAdmin(Order order, int sequence, OrderStatus status,
			@Nullable CancellationReason cancellationReason, Instant changedAt, AdminActor by,
			@Nullable StatusNote note) {
		return new OrderStatusChange(order, sequence, status, cancellationReason, changedAt, by, note);
	}

}

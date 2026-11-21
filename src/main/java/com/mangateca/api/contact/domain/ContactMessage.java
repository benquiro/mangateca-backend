package com.mangateca.api.contact.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Mensaje del formulario de contacto (feature 034, US10, research R15). Nace {@code PENDING}; {@code PENDING →
 * HANDLED} es idempotente. Se borra a los 24 meses de su creación (FR-028a). El formato del correo se comprueba aquí,
 * sin el tipo de otro módulo (principio I).
 */
@Entity
@Table(name = "contact_messages")
public class ContactMessage {

	public static final int MAX_NAME_LENGTH = 100;

	/** Longitud máxima de un correo (RFC 5321). */
	public static final int MAX_EMAIL_LENGTH = 254;

	public static final int MAX_MESSAGE_LENGTH = 5000;

	public static final int MAX_HONEYPOT_LENGTH = 500;

	/** Forma aceptada de un correo; la reutiliza el DTO para que ambas validaciones coincidan (400, nunca 500). */
	public static final String EMAIL_REGEX = "[^@\\s]+@[^@\\s]+\\.[^@\\s]+";

	private static final Pattern EMAIL = Pattern.compile(EMAIL_REGEX);

	@Id
	@Column(name = "id")
	private UUID id;

	@Column(name = "name", nullable = false, length = MAX_NAME_LENGTH)
	private String name;

	@Column(name = "email", nullable = false, length = MAX_EMAIL_LENGTH)
	private String email;

	@Enumerated(EnumType.STRING)
	@Column(name = "subject", nullable = false, length = 16)
	private ContactSubject subject;

	@Column(name = "order_id")
	private @Nullable UUID orderId;

	@Column(name = "product_id")
	private @Nullable UUID productId;

	@Column(name = "user_id")
	private @Nullable UUID userId;

	@Column(name = "message", nullable = false, length = MAX_MESSAGE_LENGTH)
	private String message;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 16)
	private ContactMessageStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "handled_at")
	private @Nullable Instant handledAt;

	protected ContactMessage() {
		// requerido por JPA; los campos los asigna el proveedor
	}

	private ContactMessage(String name, String email, ContactSubject subject, String message, @Nullable UUID orderId,
			@Nullable UUID productId, @Nullable UUID userId, Instant now) {
		this.id = UUID.randomUUID();
		this.name = require("El nombre", name, MAX_NAME_LENGTH);
		this.email = requireEmail(email);
		this.subject = Objects.requireNonNull(subject, "El motivo es obligatorio.");
		this.orderId = orderId;
		this.productId = productId;
		this.userId = userId;
		this.message = require("El mensaje", message, MAX_MESSAGE_LENGTH);
		this.status = ContactMessageStatus.PENDING;
		this.createdAt = now;
	}

	/**
	 * Mensaje nuevo en {@code PENDING}. Recorta los espacios de los extremos y rechaza con
	 * {@link IllegalArgumentException} un campo vacío, demasiado largo o un correo mal formado.
	 */
	public static ContactMessage receive(String name, String email, ContactSubject subject, String message, Instant now) {
		return receive(name, email, subject, message, null, null, now);
	}

	/**
	 * Mensaje nuevo en {@code PENDING} con referencias opcionales a pedido o producto.
	 */
	public static ContactMessage receive(String name, String email, ContactSubject subject, String message,
			@Nullable UUID orderId, @Nullable UUID productId, Instant now) {
		return receive(name, email, subject, message, orderId, productId, null, now);
	}

	/**
	 * Mensaje nuevo en {@code PENDING} con la cuenta del remitente, que es {@code null} si escribió sin sesión.
	 */
	public static ContactMessage receive(String name, String email, ContactSubject subject, String message,
			@Nullable UUID orderId, @Nullable UUID productId, @Nullable UUID userId, Instant now) {
		return new ContactMessage(name, email, subject, message, orderId, productId, userId, now);
	}

	/**
	 * {@code PENDING → HANDLED}; si ya estaba atendido no cambia nada y conserva su {@code handledAt}.
	 * @return {@code true} si cambió de estado
	 */
	public boolean markHandled(Instant now) {
		if (this.status == ContactMessageStatus.HANDLED) {
			return false;
		}
		this.status = ContactMessageStatus.HANDLED;
		this.handledAt = now;
		return true;
	}

	/**
	 * {@code HANDLED → PENDING}: reabre el mensaje y borra su {@code handledAt}; si ya estaba pendiente no cambia nada.
	 * @return {@code true} si cambió de estado
	 */
	public boolean reopen() {
		if (this.status == ContactMessageStatus.PENDING) {
			return false;
		}
		this.status = ContactMessageStatus.PENDING;
		this.handledAt = null;
		return true;
	}

	private static String require(String field, String value, int maxLength) {
		String stripped = value.strip();
		if (stripped.isEmpty()) {
			throw new IllegalArgumentException(field + " no puede estar vacío.");
		}
		if (stripped.length() > maxLength) {
			throw new IllegalArgumentException(field + " no puede superar " + maxLength + " caracteres.");
		}
		return stripped;
	}

	private static String requireEmail(String email) {
		String stripped = require("El correo", email, MAX_EMAIL_LENGTH);
		if (!EMAIL.matcher(stripped).matches()) {
			throw new IllegalArgumentException("El correo no tiene un formato válido.");
		}
		return stripped;
	}

	public UUID getId() {
		return this.id;
	}

	public String getName() {
		return this.name;
	}

	public String getEmail() {
		return this.email;
	}

	public ContactSubject getSubject() {
		return this.subject;
	}

	public @Nullable UUID getOrderId() {
		return this.orderId;
	}

	public @Nullable UUID getUserId() {
		return this.userId;
	}

	public @Nullable UUID getProductId() {
		return this.productId;
	}

	public String getMessage() {
		return this.message;
	}

	public ContactMessageStatus getStatus() {
		return this.status;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public @Nullable Instant getHandledAt() {
		return this.handledAt;
	}

}

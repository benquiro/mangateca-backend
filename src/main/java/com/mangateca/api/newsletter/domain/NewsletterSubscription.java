package com.mangateca.api.newsletter.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * Suscripción al boletín con doble confirmación (feature 034, research R14). {@code PENDING → CONFIRMED} solo con la
 * credencial vigente (7 días); {@code PENDING | CONFIRMED → UNSUBSCRIBED} anula el correo y las credenciales
 * (FR-028a). El formato del correo se comprueba aquí, sin el tipo de otro módulo (principio I).
 */
@Entity
@Table(name = "newsletter_subscriptions")
public class NewsletterSubscription {

	/** Vigencia de la credencial de confirmación (FR-022). */
	public static final Duration CONFIRMATION_VALIDITY = Duration.ofDays(7);

	/** Longitud máxima de un correo (RFC 5321). */
	public static final int MAX_EMAIL_LENGTH = 254;

	/** Forma aceptada de un correo; la reutiliza el DTO para que ambas validaciones coincidan (400, nunca 500). */
	public static final String EMAIL_REGEX = "[^@\\s]+@[^@\\s]+\\.[^@\\s]+";

	private static final Pattern EMAIL = Pattern.compile(EMAIL_REGEX);

	@Id
	@Column(name = "id")
	private UUID id;

	@Column(name = "email", length = MAX_EMAIL_LENGTH)
	private @Nullable String email;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 16)
	private NewsletterStatus status;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "confirmation_token_hash", length = 64)
	private @Nullable String confirmationTokenHash;

	@Column(name = "confirmation_expires_at")
	private @Nullable Instant confirmationExpiresAt;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "unsubscribe_token_hash", length = 64)
	private @Nullable String unsubscribeTokenHash;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "confirmed_at")
	private @Nullable Instant confirmedAt;

	@Column(name = "unsubscribed_at")
	private @Nullable Instant unsubscribedAt;

	protected NewsletterSubscription() {
		// requerido por JPA; los campos los asigna el proveedor
	}

	private NewsletterSubscription(String email, NewsletterToken confirmation, NewsletterToken unsubscribe,
			Instant now) {
		this.id = UUID.randomUUID();
		this.email = email;
		this.status = NewsletterStatus.PENDING;
		this.createdAt = now;
		issue(confirmation, unsubscribe, now);
	}

	/** Suscripción nueva en {@code PENDING}; normaliza el correo a minúsculas y rechaza uno mal formado. */
	public static NewsletterSubscription pending(String email, NewsletterToken confirmation,
			NewsletterToken unsubscribe, Instant now) {
		return new NewsletterSubscription(normalize(email), confirmation, unsubscribe, now);
	}

	/** Correo en minúsculas y recortado; {@link IllegalArgumentException} si no tiene forma de correo. */
	public static String normalize(String email) {
		String normalized = email.strip().toLowerCase(Locale.ROOT);
		if (normalized.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(normalized).matches()) {
			throw new IllegalArgumentException("El correo no tiene un formato válido.");
		}
		return normalized;
	}

	/**
	 * Intento de suscribir un correo que ya tiene fila. En {@code PENDING} emite credenciales nuevas (las anteriores
	 * dejan de valer) y pide reenviar el correo; en cualquier otro estado no cambia nada.
	 * @return {@code true} si hay que enviar un correo de confirmación nuevo
	 */
	public boolean resubscribe(NewsletterToken confirmation, NewsletterToken unsubscribe, Instant now) {
		if (this.status != NewsletterStatus.PENDING) {
			return false;
		}
		issue(confirmation, unsubscribe, now);
		return true;
	}

	/** {@code true} si la credencial de confirmación ya no vale en {@code now} (más de 7 días). */
	public boolean isConfirmationExpiredAt(Instant now) {
		Instant expiresAt = this.confirmationExpiresAt;
		return expiresAt == null || now.isAfter(expiresAt);
	}

	/** {@code PENDING → CONFIRMED}; la credencial de confirmación queda invalidada. */
	public void confirm(Instant now) {
		if (this.status != NewsletterStatus.PENDING) {
			throw new IllegalStateException("Solo una suscripción pendiente se puede confirmar.");
		}
		if (isConfirmationExpiredAt(now)) {
			throw new IllegalStateException("La credencial de confirmación está vencida.");
		}
		this.status = NewsletterStatus.CONFIRMED;
		this.confirmedAt = now;
		this.confirmationTokenHash = null;
		this.confirmationExpiresAt = null;
	}

	/** Baja idempotente: borra el correo y ambas credenciales (FR-028a). */
	public void unsubscribe(Instant now) {
		if (this.status == NewsletterStatus.UNSUBSCRIBED) {
			return;
		}
		this.status = NewsletterStatus.UNSUBSCRIBED;
		this.email = null;
		this.confirmationTokenHash = null;
		this.confirmationExpiresAt = null;
		this.unsubscribeTokenHash = null;
		this.unsubscribedAt = now;
	}

	private void issue(NewsletterToken confirmation, NewsletterToken unsubscribe, Instant now) {
		this.confirmationTokenHash = confirmation.hash();
		this.confirmationExpiresAt = now.plus(CONFIRMATION_VALIDITY);
		this.unsubscribeTokenHash = unsubscribe.hash();
	}

	public UUID getId() {
		return this.id;
	}

	public @Nullable String getEmail() {
		return this.email;
	}

	public NewsletterStatus getStatus() {
		return this.status;
	}

	public @Nullable String getConfirmationTokenHash() {
		return this.confirmationTokenHash;
	}

	public @Nullable Instant getConfirmationExpiresAt() {
		return this.confirmationExpiresAt;
	}

	public @Nullable String getUnsubscribeTokenHash() {
		return this.unsubscribeTokenHash;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public @Nullable Instant getConfirmedAt() {
		return this.confirmedAt;
	}

	public @Nullable Instant getUnsubscribedAt() {
		return this.unsubscribedAt;
	}

}

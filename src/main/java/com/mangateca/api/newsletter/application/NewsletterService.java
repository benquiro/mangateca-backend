package com.mangateca.api.newsletter.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.mail.EmailSender;
import com.mangateca.api.newsletter.domain.NewsletterStatus;
import com.mangateca.api.newsletter.domain.NewsletterSubscription;
import com.mangateca.api.newsletter.domain.NewsletterSubscriptionRepository;
import com.mangateca.api.newsletter.domain.NewsletterToken;
import com.mangateca.api.platform.security.RateLimitDecision.Rejected;
import com.mangateca.api.platform.security.SharedRateLimiter;

/**
 * Boletín con doble confirmación (feature 034, research R14). Suscribir responde siempre igual; confirmar falla con un
 * 404 genérico; darse de baja siempre tiene éxito. Nada de esto revela si un correo existe.
 */
@Service
public class NewsletterService {

	/** Correos de confirmación por dirección y día (descarte silencioso al superarlos). */
	static final int MAX_EMAILS_PER_DAY = 3;

	private static final Duration EMAIL_WINDOW = Duration.ofDays(1);

	private static final String EMAIL_SCOPE = "newsletter-confirmation-email";

	private final NewsletterSubscriptionRepository repository;

	private final NewsletterEmails emails;

	private final EmailSender emailSender;

	private final SharedRateLimiter rateLimiter;

	private final Clock clock;

	NewsletterService(NewsletterSubscriptionRepository repository, NewsletterEmails emails, EmailSender emailSender,
			SharedRateLimiter rateLimiter, Clock clock) {
		this.repository = repository;
		this.emails = emails;
		this.emailSender = emailSender;
		this.rateLimiter = rateLimiter;
		this.clock = clock;
	}

	/**
	 * Registra la suscripción pendiente y envía el correo de confirmación. Un correo confirmado no cambia ni recibe
	 * correo; uno pendiente recibe credenciales nuevas (las anteriores dejan de valer). Pasado el tope diario de
	 * correos por dirección, no hace nada.
	 */
	@Transactional
	public void subscribe(String rawEmail) {
		String email = NewsletterSubscription.normalize(rawEmail);
		Instant now = this.clock.instant();
		Optional<NewsletterSubscription> existing = this.repository.findByEmailForUpdate(email);
		if (existing.isPresent() && existing.get().getStatus() != NewsletterStatus.PENDING) {
			return;
		}
		if (this.rateLimiter.consumeWindow(EMAIL_SCOPE, email, EMAIL_WINDOW, MAX_EMAILS_PER_DAY) instanceof Rejected) {
			return;
		}
		NewsletterToken confirmation = NewsletterToken.generate();
		NewsletterToken unsubscribe = NewsletterToken.generate();
		if (existing.isPresent()) {
			existing.get().resubscribe(confirmation, unsubscribe, now);
		}
		else if (!insert(email, confirmation, unsubscribe, now)) {
			return; // otra transacción creó la fila a la vez y es la que envía el correo
		}
		this.emailSender.send(this.emails.confirmation(email, confirmation.value(), unsubscribe.value()));
	}

	/**
	 * Confirma con la credencial del enlace.
	 * @return {@code false} si la credencial no existe, ya se usó o venció; una pendiente vencida se borra
	 */
	@Transactional
	public boolean confirm(String token) {
		Instant now = this.clock.instant();
		Optional<NewsletterSubscription> found = this.repository
			.findByConfirmationTokenHashForUpdate(NewsletterToken.hash(token));
		if (found.isEmpty()) {
			return false;
		}
		NewsletterSubscription subscription = found.get();
		if (subscription.isConfirmationExpiredAt(now)) {
			this.repository.delete(subscription);
			return false;
		}
		subscription.confirm(now);
		return true;
	}

	/** Baja idempotente: con una credencial que no corresponde a nada no hace nada. */
	@Transactional
	public void unsubscribe(String token) {
		Instant now = this.clock.instant();
		this.repository.findByUnsubscribeTokenHashForUpdate(NewsletterToken.hash(token))
			.ifPresent(subscription -> subscription.unsubscribe(now));
	}

	/** Borra las suscripciones pendientes cuya credencial ya venció (limpieza diaria, FR-028a). */
	@Transactional
	public int purgeExpiredPending() {
		return this.repository.deleteExpired(NewsletterStatus.PENDING, this.clock.instant());
	}

	private boolean insert(String email, NewsletterToken confirmation, NewsletterToken unsubscribe, Instant now) {
		NewsletterSubscription subscription = NewsletterSubscription.pending(email, confirmation, unsubscribe, now);
		Instant expiresAt = subscription.getConfirmationExpiresAt();
		String confirmationHash = subscription.getConfirmationTokenHash();
		String unsubscribeHash = subscription.getUnsubscribeTokenHash();
		if (expiresAt == null || confirmationHash == null || unsubscribeHash == null) {
			throw new IllegalStateException("Una suscripción pendiente siempre tiene credenciales y vigencia.");
		}
		return this.repository.insertPendingIfAbsent(subscription.getId(), email, confirmationHash, expiresAt,
				unsubscribeHash, now) == 1;
	}

}

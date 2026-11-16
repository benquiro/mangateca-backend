package com.mangateca.api.newsletter.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** US9 / FR-021, FR-022, FR-028a: transiciones de la suscripción y vigencia de la credencial de confirmación. */
class NewsletterSubscriptionTests {

	private static final Instant NOW = Instant.parse("2026-11-16T12:00:00Z");

	private static NewsletterSubscription pending() {
		return NewsletterSubscription.pending("Lector@Example.com", NewsletterToken.generate(),
				NewsletterToken.generate(), NOW);
	}

	@Test
	@DisplayName("una suscripción nueva es PENDING, guarda el correo en minúsculas y la credencial vence a los 7 días")
	void newSubscriptionIsPendingWithSevenDaysOfValidity() {
		NewsletterSubscription subscription = pending();

		assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.PENDING);
		assertThat(subscription.getEmail()).isEqualTo("lector@example.com");
		assertThat(subscription.getConfirmationExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
		assertThat(subscription.getConfirmationTokenHash()).hasSize(64);
		assertThat(subscription.getUnsubscribeTokenHash()).hasSize(64);
	}

	@Test
	@DisplayName("un correo con formato inválido se rechaza en el dominio")
	void invalidEmailIsRejected() {
		assertThatIllegalArgumentException().isThrownBy(() -> NewsletterSubscription.pending("no-es-un-correo",
				NewsletterToken.generate(), NewsletterToken.generate(), NOW));
		assertThatIllegalArgumentException().isThrownBy(() -> NewsletterSubscription
			.pending("a".repeat(250) + "@x.cl", NewsletterToken.generate(), NewsletterToken.generate(), NOW));
	}

	@Test
	@DisplayName("PENDING → CONFIRMED con la credencial vigente (hasta 7 días); la credencial de confirmación se invalida")
	void confirmsWithAValidCredential() {
		NewsletterSubscription subscription = pending();
		Instant lastValidInstant = NOW.plus(Duration.ofDays(7));

		assertThat(subscription.isConfirmationExpiredAt(lastValidInstant)).isFalse();
		subscription.confirm(lastValidInstant);

		assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.CONFIRMED);
		assertThat(subscription.getConfirmedAt()).isEqualTo(lastValidInstant);
		assertThat(subscription.getConfirmationTokenHash()).isNull();
		assertThat(subscription.getConfirmationExpiresAt()).isNull();
		assertThat(subscription.getUnsubscribeTokenHash()).hasSize(64);
	}

	@Test
	@DisplayName("con la credencial vencida (más de 7 días) no se puede confirmar")
	void expiredCredentialCannotConfirm() {
		NewsletterSubscription subscription = pending();
		Instant afterExpiry = NOW.plus(Duration.ofDays(7)).plusSeconds(1);

		assertThat(subscription.isConfirmationExpiredAt(afterExpiry)).isTrue();
		assertThatIllegalStateException().isThrownBy(() -> subscription.confirm(afterExpiry));
		assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.PENDING);
	}

	@Test
	@DisplayName("darse de baja desde PENDING o CONFIRMED anula el correo y ambas credenciales")
	void unsubscribeErasesTheEmailAndBothHashes() {
		NewsletterSubscription fromPending = pending();
		NewsletterSubscription fromConfirmed = pending();
		fromConfirmed.confirm(NOW);

		for (NewsletterSubscription subscription : new NewsletterSubscription[] { fromPending, fromConfirmed }) {
			subscription.unsubscribe(NOW.plusSeconds(60));

			assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.UNSUBSCRIBED);
			assertThat(subscription.getEmail()).isNull();
			assertThat(subscription.getConfirmationTokenHash()).isNull();
			assertThat(subscription.getUnsubscribeTokenHash()).isNull();
			assertThat(subscription.getConfirmationExpiresAt()).isNull();
			assertThat(subscription.getUnsubscribedAt()).isEqualTo(NOW.plusSeconds(60));
		}
	}

	@Test
	@DisplayName("una baja repetida no cambia nada")
	void unsubscribeIsIdempotent() {
		NewsletterSubscription subscription = pending();
		subscription.unsubscribe(NOW.plusSeconds(60));

		subscription.unsubscribe(NOW.plusSeconds(120));

		assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.UNSUBSCRIBED);
		assertThat(subscription.getUnsubscribedAt()).isEqualTo(NOW.plusSeconds(60));
	}

	@Test
	@DisplayName("el reenvío en PENDING invalida las credenciales anteriores y reinicia la vigencia")
	void resubscribingAPendingOneReplacesTheCredentials() {
		NewsletterSubscription subscription = pending();
		String oldConfirmation = subscription.getConfirmationTokenHash();
		String oldUnsubscribe = subscription.getUnsubscribeTokenHash();
		Instant later = NOW.plus(Duration.ofDays(3));

		boolean resend = subscription.resubscribe(NewsletterToken.generate(), NewsletterToken.generate(), later);

		assertThat(resend).isTrue();
		assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.PENDING);
		assertThat(subscription.getConfirmationTokenHash()).isNotEqualTo(oldConfirmation);
		assertThat(subscription.getUnsubscribeTokenHash()).isNotEqualTo(oldUnsubscribe);
		assertThat(subscription.getConfirmationExpiresAt()).isEqualTo(later.plus(Duration.ofDays(7)));
	}

	@Test
	@DisplayName("una suscripción CONFIRMED no cambia al resuscribirse y no pide correo")
	void resubscribingAConfirmedOneChangesNothing() {
		NewsletterSubscription subscription = pending();
		subscription.confirm(NOW);
		String unsubscribeHash = subscription.getUnsubscribeTokenHash();

		boolean resend = subscription.resubscribe(NewsletterToken.generate(), NewsletterToken.generate(),
				NOW.plusSeconds(60));

		assertThat(resend).isFalse();
		assertThat(subscription.getStatus()).isEqualTo(NewsletterStatus.CONFIRMED);
		assertThat(subscription.getUnsubscribeTokenHash()).isEqualTo(unsubscribeHash);
		assertThat(subscription.getConfirmedAt()).isEqualTo(NOW);
	}

}

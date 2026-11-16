package com.mangateca.api.platform.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Cuotas de peticiones ({@code mangateca.rate-limit}, FR-002): por minuto la general y la de autenticacion, por
 * hora la de solicitudes de recuperacion de contrasena (feature 012) y la de creacion de carritos de invitado
 * la de las rutas anonimas del boletin y la del formulario de contacto (feature 034). Un valor menor que 1 impide arrancar.
 */
@ConfigurationProperties("mangateca.rate-limit")
public record RateLimitProperties(@DefaultValue("10") int authRequestsPerMinute,
		@DefaultValue("120") int generalRequestsPerMinute, @DefaultValue("10") int passwordRecoveryRequestsPerHour,
		@DefaultValue("20") int guestCartCreationsPerHour, @DefaultValue("5") int newsletterRequestsPerHour,
		@DefaultValue("5") int contactRequestsPerHour) {

	public RateLimitProperties {
		require("mangateca.rate-limit.auth-requests-per-minute", authRequestsPerMinute);
		require("mangateca.rate-limit.general-requests-per-minute", generalRequestsPerMinute);
		require("mangateca.rate-limit.password-recovery-requests-per-hour", passwordRecoveryRequestsPerHour);
		require("mangateca.rate-limit.guest-cart-creations-per-hour", guestCartCreationsPerHour);
		require("mangateca.rate-limit.newsletter-requests-per-hour", newsletterRequestsPerHour);
		require("mangateca.rate-limit.contact-requests-per-hour", contactRequestsPerHour);
	}

	int limitFor(Quota quota) {
		return switch (quota) {
			case AUTH -> this.authRequestsPerMinute;
			case GENERAL -> this.generalRequestsPerMinute;
			case PASSWORD_RECOVERY -> this.passwordRecoveryRequestsPerHour;
			case GUEST_CART_CREATION -> this.guestCartCreationsPerHour;
			case NEWSLETTER -> this.newsletterRequestsPerHour;
			case CONTACT -> this.contactRequestsPerHour;
		};
	}

	private static void require(String property, int value) {
		if (value < 1) {
			throw new IllegalArgumentException("Valor invalido en la propiedad " + property + ": " + value
					+ ". Se esperaba un entero mayor o igual que 1.");
		}
	}

}

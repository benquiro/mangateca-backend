package com.mangateca.api.newsletter.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.mangateca.api.newsletter.domain.NewsletterSubscription;

/** Cuerpo de {@code subscribeNewsletter}; el patrón es el mismo que aplica el dominio. */
public record SubscribeRequest(@NotBlank @Email @Size(max = 254, message = "el correo no puede superar 254 caracteres")
		@Pattern(regexp = NewsletterSubscription.EMAIL_REGEX,
				message = "debe ser una dirección de correo electrónico con formato correcto") String email) {
}

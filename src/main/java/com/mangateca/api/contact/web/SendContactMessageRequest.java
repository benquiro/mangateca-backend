package com.mangateca.api.contact.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.mangateca.api.contact.domain.ContactMessage;

/** Cuerpo de {@code sendContactMessage}; el patrón del correo es el mismo que aplica el dominio. */
public record SendContactMessageRequest(
		@NotBlank(message = "el nombre es obligatorio") @Size(max = ContactMessage.MAX_NAME_LENGTH,
				message = "el nombre no puede superar 100 caracteres") String name,
		@NotBlank(message = "el correo es obligatorio") @Email @Size(max = ContactMessage.MAX_EMAIL_LENGTH,
				message = "el correo no puede superar 254 caracteres") @Pattern(regexp = ContactMessage.EMAIL_REGEX,
						message = "debe ser una dirección de correo electrónico con formato correcto") String email,
		@NotBlank(message = "el asunto es obligatorio") @Size(max = ContactMessage.MAX_SUBJECT_LENGTH,
				message = "el asunto no puede superar 150 caracteres") String subject,
		@NotBlank(message = "el mensaje es obligatorio") @Size(max = ContactMessage.MAX_MESSAGE_LENGTH,
				message = "el mensaje no puede superar 5000 caracteres") String message) {
}

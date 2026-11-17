package com.mangateca.api.contact.web;

import com.mangateca.api.contact.domain.ContactMessage;
import com.mangateca.api.contact.domain.ContactSubject;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code sendContactMessage}; el patrón del correo es el mismo que aplica el dominio. */
public record SendContactMessageRequest(
		@NotBlank(message = "el nombre es obligatorio") @Size(max = ContactMessage.MAX_NAME_LENGTH,
				message = "el nombre no puede superar 100 caracteres") String name,
		@NotBlank(message = "el correo es obligatorio") @Email @Size(max = ContactMessage.MAX_EMAIL_LENGTH,
				message = "el correo no puede superar 254 caracteres") @Pattern(regexp = ContactMessage.EMAIL_REGEX,
						message = "debe ser una dirección de correo electrónico con formato correcto") String email,
		@NotNull(message = "el motivo es obligatorio") ContactSubject subject,
		@NotBlank(message = "el mensaje es obligatorio") @Size(max = ContactMessage.MAX_MESSAGE_LENGTH,
				message = "el mensaje no puede superar 5000 caracteres") String message,
		@Schema(nullable = true, description = "Pedido relacionado, si aplica. Solo con sesión y de un pedido del usuario; sin sesión se ignora.") @Nullable UUID orderId,
		@Schema(nullable = true, description = "Producto relacionado, si aplica. Debe existir en el catálogo.") @Nullable UUID productId,
		@Schema(nullable = true, description = "Campo trampa anti-spam; omitir o enviar vacío.") @Size(
				max = ContactMessage.MAX_HONEYPOT_LENGTH) @Nullable String website) {
}

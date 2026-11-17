package com.mangateca.api.contact.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.mangateca.api.contact.application.ContactMessageService;

/** Ruta pública del formulario de contacto (feature 034, US10; puntos 5 y 6). */
@RestController
@Tag(name = "Contact",
		description = "Formulario de contacto con sesión opcional. Límite: 5 peticiones por hora desde la misma IP.")
public class ContactMessageController {

	private final ContactMessageService service;

	private final ContactMapper mapper;

	public ContactMessageController(ContactMessageService service, ContactMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@PostMapping("/api/v1/contact-messages")
	@SecurityRequirements
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "sendContactMessage", summary = "Enviar un mensaje de contacto (US10)",
			description = "Registra el mensaje como `PENDING` y responde solo `id`, `status` y `createdAt`, sin reenviar los datos escritos. `subject` admite `ORDER`, `SHIPPING`, `RETURN`, `PRODUCT`, `ACCOUNT` u `OTHER`; `orderId` y `productId` son opcionales: con sesión, `orderId` debe pertenecer al usuario (400 si no); sin sesión se ignora; `productId` debe existir (400 si no). Si `website` viene relleno, el envío se descarta silenciosamente. Límite: 5 peticiones por hora desde la misma IP.")
	@ApiResponse(responseCode = "201", description = "Mensaje registrado")
	@ApiResponse(responseCode = "400", description = "Campos inválidos, con el detalle por campo",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Demasiadas peticiones; cabecera `Retry-After`",
			headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ContactMessageReceiptResponse send(@AuthenticationPrincipal @Nullable Jwt jwt,
			@Valid @RequestBody SendContactMessageRequest request) {
		@Nullable UUID customerId = parseCustomerId(jwt);
		return this.mapper.toReceipt(this.service.send(request.name(), request.email(),
				Objects.requireNonNull(request.subject()), request.message(), request.orderId(), request.productId(),
				customerId, request.website()));
	}

	private static @Nullable UUID parseCustomerId(@Nullable Jwt jwt) {
		if (jwt == null) {
			return null;
		}
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
		}
	}

}

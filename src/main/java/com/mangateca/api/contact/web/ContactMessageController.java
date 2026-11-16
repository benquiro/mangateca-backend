package com.mangateca.api.contact.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.contact.application.ContactMessageService;

/** Ruta anónima del formulario de contacto (feature 034, US10, research R15). */
@RestController
@Tag(name = "Contact",
		description = "Formulario de contacto sin sesión. Límite: 5 peticiones por hora desde la misma IP.")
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
			description = "Registra el mensaje como `PENDING` y responde solo `id`, `status` y `createdAt`, sin reenviar los datos escritos. `name` y `subject` no pueden estar vacíos; `message` admite hasta 5.000 caracteres. Se conserva 24 meses. Límite: 5 peticiones por hora desde la misma IP.")
	@ApiResponse(responseCode = "201", description = "Mensaje registrado")
	@ApiResponse(responseCode = "400", description = "Campos inválidos, con el detalle por campo",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Demasiadas peticiones; cabecera `Retry-After`",
			headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ContactMessageReceiptResponse send(@Valid @RequestBody SendContactMessageRequest request) {
		return this.mapper.toReceipt(
				this.service.send(request.name(), request.email(), request.subject(), request.message()));
	}

}

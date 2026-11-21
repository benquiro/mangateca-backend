package com.mangateca.api.contact.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.contact.application.ContactMessageAdminService;
import com.mangateca.api.contact.domain.ContactMessage;
import com.mangateca.api.contact.domain.ContactMessageStatus;
import com.mangateca.api.contact.domain.ContactSubject;

/** Bandeja de los mensajes de contacto. Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/contact-messages")
@Tag(name = "Admin Contact")
public class AdminContactMessageController {

	private final ContactMessageAdminService service;

	private final ContactMapper mapper;

	public AdminContactMessageController(ContactMessageAdminService service, ContactMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "listContactMessages", summary = "Listar los mensajes de contacto (US10)",
			description = "Del más reciente al más antiguo (`createdAt` descendente y `id`), sin el cuerpo del mensaje. `status` (`PENDING` o `HANDLED`) y `subject` (`ORDER`, `SHIPPING`, `RETURN`, `PRODUCT`, `ACCOUNT`, `OTHER`) filtran el listado. `size` máximo 100; fuera de rango responde 400.")
	@ApiResponse(responseCode = "200", description = "Página de mensajes")
	@ApiResponse(responseCode = "400", description = "Paginación o filtro inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<ContactMessageSummaryResponse> list(
			@RequestParam(required = false) @Nullable ContactMessageStatus status,
			@RequestParam(required = false) @Nullable ContactSubject subject,
			@Valid @ModelAttribute PageParams paging) {
		return PageResponse
			.from(this.service.list(status, subject, paging.toPageRequest()).map(this.mapper::toSummary));
	}

	@GetMapping("/{id}")
	@Operation(operationId = "getContactMessage", summary = "Leer un mensaje de contacto completo (US10)")
	@ApiResponse(responseCode = "200", description = "Mensaje completo")
	@ApiResponse(responseCode = "400", description = "Identificador mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "El mensaje no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ContactMessageResponse get(@PathVariable UUID id) {
		return this.mapper.toResponse(this.service.get(id));
	}

	@PutMapping("/{id}/status")
	@Operation(operationId = "updateContactMessageStatus", summary = "Marcar un mensaje como atendido o reabrirlo (US10)",
			description = "`HANDLED` atiende un mensaje pendiente y es idempotente: marcar un mensaje ya atendido responde 200 y conserva su `handledAt`. `PENDING` reabre un mensaje atendido y borra su `handledAt`; reabrir uno pendiente responde 200 sin cambios.")
	@ApiResponse(responseCode = "200", description = "Mensaje atendido")
	@ApiResponse(responseCode = "400", description = "Estado ausente o distinto de `HANDLED` y `PENDING`",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "El mensaje no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ContactMessageResponse updateStatus(@PathVariable UUID id,
			@Valid @RequestBody ContactMessageStatusRequest request) {
		ContactMessage message = request.status() == ContactMessageStatusRequest.Target.PENDING
				? this.service.reopen(id) : this.service.markHandled(id);
		return this.mapper.toResponse(message);
	}

}

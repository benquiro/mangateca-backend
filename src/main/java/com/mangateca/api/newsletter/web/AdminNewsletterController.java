package com.mangateca.api.newsletter.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.newsletter.application.NewsletterAdminService;

/** Listado de las suscripciones confirmadas (FR-023). Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/newsletter-subscriptions")
@Tag(name = "Admin Newsletter")
public class AdminNewsletterController {

	private final NewsletterAdminService service;

	private final NewsletterMapper mapper;

	public AdminNewsletterController(NewsletterAdminService service, NewsletterMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "listNewsletterSubscriptions", summary = "Listar las suscripciones confirmadas (US9)",
			description = "Solo las `CONFIRMED`, la confirmación más reciente primero. `size` máximo 100; fuera de rango responde 400.")
	@ApiResponse(responseCode = "200", description = "Página de suscripciones confirmadas")
	@ApiResponse(responseCode = "400", description = "Paginación inválida",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<NewsletterSubscriptionResponse> list(@Valid @ModelAttribute PageParams paging) {
		return PageResponse.from(this.service.listConfirmed(paging.toPageRequest()).map(this.mapper::toResponse));
	}

}

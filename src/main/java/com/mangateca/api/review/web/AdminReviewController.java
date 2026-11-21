package com.mangateca.api.review.web;

import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.review.application.ReviewModerationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Moderación de reseñas para el administrador (US4). Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/reviews")
@Tag(name = "Admin Reviews")
public class AdminReviewController {

	private final ReviewModerationService moderationService;

	private final ReviewMapper mapper;

	private final AccountEmails accountEmails;

	public AdminReviewController(ReviewModerationService moderationService, ReviewMapper mapper,
			AccountEmails accountEmails) {
		this.moderationService = moderationService;
		this.mapper = mapper;
		this.accountEmails = accountEmails;
	}

	@GetMapping
	@Operation(operationId = "adminListReviews", summary = "Listar y filtrar todas las reseñas (US4)",
			description = "Filtros opcionales y combinables (todos deben cumplirse): `productId`, `status`, `rating` y `userId` (reseñas de una cuenta). Orden: de la más reciente a la más antigua. Incluye reseñas de productos en cualquier estado y los datos de ocultación vigentes.")
	@ApiResponse(responseCode = "200", description = "Página de reseñas que cumplen los filtros.")
	@ApiResponse(responseCode = "400", description = "Filtro o paginación inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<AdminReviewResponse> list(@Valid @ModelAttribute AdminReviewSearchRequest request) {
		return PageResponse.from(moderationService
			.list(request.productId(), request.status(), request.rating(), request.userId(), request.toPageable())
			.map(mapper::toResponse));
	}

	@PutMapping("/{reviewId}/status")
	@Operation(operationId = "adminChangeReviewStatus", summary = "Ocultar o volver a mostrar una reseña (US4)",
			description = "HIDDEN exige `reason` (1 a 500 caracteres tras recortar) y registra administrador y fecha; VISIBLE prohíbe `reason` y borra los datos de ocultación. Una transición no permitida desde el estado vigente responde 409 `review-status-conflict` sin cambios. No altera el contenido de la reseña.")
	@ApiResponse(responseCode = "200", description = "Estado actualizado.")
	@ApiResponse(responseCode = "400", description = "Cuerpo o reviewId inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La reseña no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "review-status-conflict.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminReviewResponse changeStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID reviewId,
			@Valid @RequestBody ReviewStatusRequest request) {
		UUID adminId = CurrentUser.id(jwt);
		String adminEmail = this.accountEmails.findEnabledEmailById(adminId)
			.orElseThrow(() -> new InvalidBearerTokenException("El token no identifica a un usuario."));
		return mapper.toResponse(moderationService.changeStatus(adminId, adminEmail, reviewId,
				Objects.requireNonNull(request.status()), request.reason()));
	}

}

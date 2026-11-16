package com.mangateca.api.review.web;

import com.mangateca.api.review.application.ReviewAuthorService;
import com.mangateca.api.review.application.ReviewQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reseñas del cliente autenticado: crear, editar, borrar y consultar las propias (US1, US3, US5). */
@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "My Reviews", description = "Gestión de las reseñas del cliente autenticado (rol CUSTOMER): reseñar un producto recibido, consultar las propias en cualquier estado, editarlas, borrarlas y ver qué productos recibidos aún no ha reseñado. Un cliente solo puede reseñar un producto que recibió en una orden entregada y solo una vez por producto.")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class MyReviewController {

	private final ReviewAuthorService authorService;

	private final ReviewQueryService queryService;

	private final ReviewMapper mapper;

	public MyReviewController(ReviewAuthorService authorService, ReviewQueryService queryService,
			ReviewMapper mapper) {
		this.authorService = authorService;
		this.queryService = queryService;
		this.mapper = mapper;
	}

	@PostMapping("/reviews")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createReview", summary = "Reseñar un producto recibido (US1)",
			description = "Crea la reseña del cliente autenticado (rol CUSTOMER) sobre un producto que ya recibió: el producto debe estar publicado y figurar en una orden en estado DELIVERED del cliente, y el cliente no debe haberlo reseñado antes. La reseña nace VISIBLE y aparece de inmediato en la lista pública del producto; el autor sale del token, nunca del cuerpo. Orden de comprobación: cuerpo (400) -> producto publicado (409 `review-product-unavailable`, también si no existe) -> producto recibido (409 `review-product-not-received`) -> sin reseña previa (409 `review-already-exists`).")
	@ApiResponse(responseCode = "201", description = "Reseña creada.")
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "review-product-unavailable, review-product-not-received o review-already-exists.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public MyReviewResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateReviewRequest request) {
		return mapper.toResponse(authorService.create(CurrentUser.id(jwt),
				Objects.requireNonNull(request.productId()), Objects.requireNonNull(request.rating()),
				request.title(), request.comment()));
	}

	@GetMapping("/reviews")
	@Operation(operationId = "listMyReviews", summary = "Mis reseñas en cualquier estado (US3)",
			description = "Lista, paginadas y de la más reciente a la más antigua, las reseñas del cliente autenticado (rol CUSTOMER) en cualquier estado: `VISIBLE` u `HIDDEN`. Las que un administrador ocultó por moderación traen `hiddenReason` con el motivo; nunca se informa quién las ocultó ni cuándo. No modifica datos.")
	@ApiResponse(responseCode = "200", description = "Página de reseñas propias.")
	@ApiResponse(responseCode = "400", description = "Paginación inválida",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<MyReviewResponse> list(@AuthenticationPrincipal Jwt jwt,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse.from(
				queryService.myReviews(CurrentUser.id(jwt), pageParams.toPageRequest()).map(mapper::toResponse));
	}

	@PutMapping("/reviews/{reviewId}")
	@Operation(operationId = "updateMyReview", summary = "Editar mi reseña (US3)",
			description = "Reemplaza la calificación y el comentario de una reseña propia (rol CUSTOMER); un comentario ausente o en blanco borra el anterior. Al editar se registra `editedAt`. Una reseña oculta por moderación no se puede editar. Orden de comprobación: cuerpo (400) -> reseña propia (404, también si es ajena o no existe) -> reseña no oculta (409 `review-status-conflict`) -> producto publicado (409 `review-product-unavailable`) -> edición.")
	@ApiResponse(responseCode = "200", description = "Reseña editada.")
	@ApiResponse(responseCode = "400", description = "Cuerpo o reviewId inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La reseña no existe o no es del cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "review-status-conflict o review-product-unavailable.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public MyReviewResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID reviewId,
			@Valid @RequestBody UpdateReviewRequest request) {
		return mapper.toResponse(authorService.edit(CurrentUser.id(jwt), reviewId,
				Objects.requireNonNull(request.rating()), request.title(), request.comment()));
	}

	@DeleteMapping("/reviews/{reviewId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "deleteMyReview", summary = "Borrar mi reseña (US3)",
			description = "Borra de forma definitiva una reseña propia (rol CUSTOMER), sea cual sea su estado y el del producto; deja de aparecer en la lista pública y no se puede recuperar. Después, el cliente puede volver a reseñar ese producto. Si la reseña no existe o es de otro cliente, responde 404 sin distinguir ambos casos.")
	@ApiResponse(responseCode = "204", description = "Reseña borrada.")
	@ApiResponse(responseCode = "400", description = "reviewId inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La reseña no existe o no es del cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID reviewId) {
		authorService.delete(CurrentUser.id(jwt), reviewId);
	}

	@GetMapping("/reviewable-products")
	@Operation(operationId = "listReviewableProducts", summary = "Productos que puedo reseñar (US5)",
			description = "Lista, paginados, los productos publicados que el cliente autenticado (rol CUSTOMER) ya recibió en una orden DELIVERED y todavía no reseñó: los candidatos para `createReview`. Hay una entrada por producto, aunque lo haya recibido varias veces, ordenadas con la entrega más reciente primero; `lastDeliveredAt` es el instante del último cambio a DELIVERED de ese producto. No modifica datos.")
	@ApiResponse(responseCode = "200", description = "Página de productos por reseñar.")
	@ApiResponse(responseCode = "400", description = "Paginación inválida",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<ReviewableProductResponse> reviewableProducts(@AuthenticationPrincipal Jwt jwt,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse.from(queryService.reviewableProducts(CurrentUser.id(jwt), pageParams.toPageRequest())
			.map(mapper::toResponse));
	}

}

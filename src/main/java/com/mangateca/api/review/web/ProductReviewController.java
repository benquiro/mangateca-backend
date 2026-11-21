package com.mangateca.api.review.web;

import com.mangateca.api.review.application.ReviewQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lista pública de reseñas visibles de un producto publicado (US2). Lectura anónima. */
@RestController
@RequestMapping("/api/v1/products/{productId}/reviews")
@Tag(name = "Reviews", description = "Consulta pública de las reseñas de un producto del catálogo. No requiere autenticación. Solo se listan las reseñas visibles: las ocultas por moderación nunca aparecen. Para escribir o gestionar reseñas propias, véase el área My Reviews.")
public class ProductReviewController {

	private final ReviewQueryService queryService;

	private final ReviewMapper mapper;

	public ProductReviewController(ReviewQueryService queryService, ReviewMapper mapper) {
		this.queryService = queryService;
		this.mapper = mapper;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "listProductReviews", summary = "Reseñas visibles de un producto publicado (US2)",
			description = "Devuelve, paginadas, las reseñas visibles de un producto publicado. Es una operación pública: no requiere token ni depende del rol. Cada reseña trae la calificación (1 a 5), el comentario opcional, el nombre visible actual del autor y si proviene de una compra verificada; nunca expone el ID ni el correo del autor. Las reseñas ocultas por moderación no aparecen. El orden por defecto es `createdAt,desc` (las más recientes primero); también admite `rating,desc` y `rating,asc`, y en todos los casos desempata por la más reciente. Si el producto no existe o no está publicado, responde 404.")
	@ApiResponse(responseCode = "200", description = "Página de reseñas visibles.")
	@ApiResponse(responseCode = "400", description = "Paginación u orden inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "El producto no existe o no está publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<PublicReviewResponse> list(@PathVariable UUID productId,
			@Valid @ModelAttribute ProductReviewSearchRequest request) {
		return PageResponse.from(queryService.productReviews(productId, request.rating(), request.toPageable()).map(mapper::toResponse));
	}

}

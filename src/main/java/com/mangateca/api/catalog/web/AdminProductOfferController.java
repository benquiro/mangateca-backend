package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.catalog.application.admin.OfferAdminService;
import com.mangateca.api.catalog.application.admin.OfferAdminService.OfferView;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Gestión administrativa de las ofertas de un producto. */
@RestController
@RequestMapping("/api/v1/admin/products/{id}/offers")
@Tag(name = "Admin Offers")
public class AdminProductOfferController {

	private final OfferAdminService service;

	public AdminProductOfferController(OfferAdminService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(operationId = "listProductOffers", summary = "Todas las ofertas de un producto, por inicio",
			description = "Devuelve las ofertas pasadas, vigentes y futuras del producto ordenadas por `startsAt`; `active` indica si rige ahora.")
	@ApiResponse(responseCode = "200", description = "OK",
			content = @Content(mediaType = "application/json",
					array = @ArraySchema(schema = @Schema(implementation = AdminProductOfferResponse.class))))
	@AdminErrorResponses
	@AdminNotFoundResponse
	public List<AdminProductOfferResponse> list(@PathVariable UUID id) {
		return this.service.list(id).stream().map(AdminProductOfferController::toResponse).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createProductOffer", summary = "Crear una oferta del producto",
			description = "El periodo es `[startsAt, endsAt)`. Las ofertas de un mismo producto no pueden solaparse (409 `offer-overlap`); `previousPrice` debe ser mayor que `salePrice` y `endsAt` posterior a `startsAt` (400 por campo).")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Se solapa con otra oferta del producto (offer-overlap)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminProductOfferResponse create(@PathVariable UUID id, @Valid @RequestBody AdminProductOfferRequest request) {
		return toResponse(this.service.create(id, request.salePrice(), request.previousPrice(), request.startsAt(),
				request.endsAt()));
	}

	@PutMapping("/{offerId}")
	@Operation(operationId = "updateProductOffer", summary = "Reemplazar una oferta del producto")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Se solapa con otra oferta del producto (offer-overlap)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminProductOfferResponse update(@PathVariable UUID id, @PathVariable UUID offerId,
			@Valid @RequestBody AdminProductOfferRequest request) {
		return toResponse(this.service.update(id, offerId, request.salePrice(), request.previousPrice(),
				request.startsAt(), request.endsAt()));
	}

	@DeleteMapping("/{offerId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "deleteProductOffer", summary = "Eliminar una oferta del producto")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public void delete(@PathVariable UUID id, @PathVariable UUID offerId) {
		this.service.delete(id, offerId);
	}

	private static AdminProductOfferResponse toResponse(OfferView view) {
		return new AdminProductOfferResponse(view.offer().getId(), view.offer().getSalePrice().amount().longValueExact(),
				view.offer().getPreviousPrice().amount().longValueExact(), view.offer().getStartsAt(),
				view.offer().getEndsAt(), view.active());
	}

}

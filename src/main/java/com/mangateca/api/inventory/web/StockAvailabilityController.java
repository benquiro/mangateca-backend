package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.StockAvailabilityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

/** Disponibilidad pública del stock (disponible o agotado), sin autenticación. */
@RestController
@Tag(name = "Stock Availability")
public class StockAvailabilityController {

	private final StockAvailabilityService service;

	private final InventoryMapper mapper;

	public StockAvailabilityController(StockAvailabilityService service, InventoryMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping("/api/v1/stock-availabilities")
	@SecurityRequirements
	@Operation(operationId = "listStockAvailabilities", summary = "Consultar la disponibilidad de hasta 100 productos",
			description = "Público. Solo productos publicados, en el orden de la petición y sin repetidos; los demás se omiten. Sin cantidades.")
	@ApiResponse(responseCode = "200", description = "OK")
	@ApiResponse(responseCode = "400", description = "productIds ausente, vacío, con más de 100 elementos o mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public List<StockAvailabilityResponse> listStockAvailabilities(
			@Valid @ModelAttribute @ParameterObject StockAvailabilityQuery query) {
		return this.service.find(query.productIds()).stream().map(this.mapper::toResponse).toList();
	}

}

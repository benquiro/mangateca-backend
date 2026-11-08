package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.StockQueryService;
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

/** Listado administrativo de stocks. */
@RestController
@RequestMapping("/api/v1/admin/stock-levels")
@Tag(name = "Admin Stock")
public class AdminStockLevelController {

	private final StockQueryService service;

	private final InventoryMapper mapper;

	public AdminStockLevelController(StockQueryService service, InventoryMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "listStockLevels", summary = "Listado de stocks",
			description = "Ordenado por quantity ascendente y, a igual cantidad, por productId. Filtros combinables: lowStock (quantity <= umbral) y status (estado de publicación). Un producto recién creado aparece cuando se crea su fila de stock (asíncrono).")
	@ApiResponse(responseCode = "200", description = "Página de stocks")
	@ApiResponse(responseCode = "400", description = "Filtros o parámetros de paginación no válidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<StockLevelItemResponse> listStockLevels(@Valid @ModelAttribute StockLevelFilter filter,
			@Valid @ModelAttribute PageParams params) {
		return PageResponse.from(service
			.list(Boolean.TRUE.equals(filter.lowStock()), filter.status(), params.toPageRequest())
			.map(mapper::toResponse));
	}

}

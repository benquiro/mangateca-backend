package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.StockQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operaciones administrativas sobre el stock de un producto. */
@RestController
@RequestMapping("/api/v1/admin/products/{id}")
@Tag(name = "Admin Stock")
public class AdminStockController {

	private final StockQueryService queryService;

	private final InventoryMapper mapper;

	public AdminStockController(StockQueryService queryService, InventoryMapper mapper) {
		this.queryService = queryService;
		this.mapper = mapper;
	}

	@GetMapping("/stock")
	@Operation(operationId = "getStock", summary = "Consultar el stock de un producto",
			description = "Producto en cualquier estado. Si nunca se ajustó: quantity 0, version 0 y updatedAt = fecha de creación del producto.")
	@ApiResponse(responseCode = "200", description = "OK")
	@ApiResponse(responseCode = "400", description = "Identificador mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Producto inexistente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public StockResponse getStock(@PathVariable UUID id) {
		return mapper.toResponse(queryService.getStock(id));
	}

}

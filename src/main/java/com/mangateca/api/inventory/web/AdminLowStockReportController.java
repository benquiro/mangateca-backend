package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.StockQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Informe de productos con stock bajo del panel de administración (US4). */
@RestController
@RequestMapping("/api/v1/admin/reports/low-stock-products")
@Tag(name = "Admin Dashboard")
public class AdminLowStockReportController {

	private final StockQueryService service;

	private final InventoryMapper mapper;

	public AdminLowStockReportController(StockQueryService service, InventoryMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "adminGetLowStockReport", summary = "Productos con stock bajo (US4)",
			description = "Solo productos PUBLISHED. Stock bajo = cantidad <= umbral global (`threshold`); agotado = cantidad 0 (FR-013). Lista los 10 de menor cantidad, por cantidad asc y productId asc (FR-014). `totalUnits` suma las unidades en stock de esos mismos productos publicados.")
	@ApiResponse(responseCode = "200", description = "Resumen de stock bajo.")
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public LowStockReportResponse lowStockProducts() {
		return mapper.toResponse(service.lowStockSummary());
	}

}

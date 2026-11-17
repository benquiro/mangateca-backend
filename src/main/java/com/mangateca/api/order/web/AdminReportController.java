package com.mangateca.api.order.web;

import com.mangateca.api.order.application.reporting.OrderReportService;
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

/**
 * Informes del panel de administración servidos por {@code order}: ventas, más vendidos y órdenes pendientes. Rol ADMIN
 * por URL y por {@code @PreAuthorize} en el servicio.
 */
@RestController
@RequestMapping("/api/v1/admin/reports")
@Tag(name = "Admin Dashboard")
public class AdminReportController {

	private final OrderReportService reportService;

	private final OrderReportMapper mapper;

	public AdminReportController(OrderReportService reportService, OrderReportMapper mapper) {
		this.reportService = reportService;
		this.mapper = mapper;
	}

	@GetMapping("/sales")
	@Operation(operationId = "adminGetSalesReport", summary = "Ventas por período (US1)",
			description = "Cuenta como venta una orden PAID, SHIPPED o DELIVERED, en el día de su paso a PAID (FR-004). Las órdenes pagadas y luego canceladas con reembolso no cuentan (FR-005). Devuelve todos los intervalos del rango, con 0 los que no tienen ventas (FR-008). Semanas de lunes a domingo; la primera y la última semana o mes se recortan al rango. El monto (`amount`, totales y ticket promedio) suma solo los productos con los precios congelados en la orden: no incluye el costo de envío.")
	@ApiResponse(responseCode = "200", description = "Serie de ventas del rango.")
	@ApiResponse(responseCode = "400",
			description = "Fecha mal formada o `groupBy` desconocido (400 con su campo); `from` posterior a `to`, o rango mayor que 366 días con DAY o que 1.096 días con WEEK/MONTH, ambos extremos incluidos (400 `invalid-report-period` en `from`, FR-009).",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public SalesReportResponse sales(@Valid @ModelAttribute SalesReportParams params) {
		return mapper.toResponse(reportService.sales(params.from(), params.to(), params.groupBy()));
	}

	@GetMapping("/best-sellers")
	@Operation(operationId = "adminGetBestSellersReport", summary = "Productos más vendidos (US3)",
			description = "Solo cuentan las líneas de órdenes que cuentan como venta en el rango (mismas reglas que ventas). Orden: unidades desc, monto desc, productId asc (FR-011). Título actual del catálogo o, si el producto ya no existe, el último título congelado en una venta. Período sin ventas => `items` vacío.")
	@ApiResponse(responseCode = "200", description = "Ranking del rango.")
	@ApiResponse(responseCode = "400",
			description = "Fecha mal formada o `limit` fuera de 1..50 (400 con su campo); `from` posterior a `to` o rango mayor que 1.096 días (400 `invalid-report-period` en `from`, FR-010).",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public BestSellersReportResponse bestSellers(@Valid @ModelAttribute BestSellersReportParams params) {
		return mapper.toResponse(reportService.bestSellers(params.from(), params.to(), params.limitOrDefault()));
	}

	@GetMapping("/pending-orders")
	@Operation(operationId = "adminGetPendingOrdersReport", summary = "Órdenes pendientes (US2)",
			description = "Pendientes = PAID (esperan el despacho) y PENDING_PAYMENT (esperan el pago) (FR-015). Lista las 10 que más esperan, de la más antigua a la más reciente y, a igual instante, por id; `waitingSince` es la creación para PENDING_PAYMENT y el pago para PAID (FR-016).")
	@ApiResponse(responseCode = "200", description = "Conteos y órdenes que más esperan.")
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PendingOrdersReportResponse pendingOrders() {
		return mapper.toResponse(reportService.pendingOrders());
	}

}

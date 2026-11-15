package com.mangateca.api.inventory.web;

import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.inventory.application.StockAdjustmentService;
import com.mangateca.api.inventory.application.StockQueryService;
import com.mangateca.api.inventory.domain.AdminRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Operaciones administrativas sobre el stock de un producto. */
@RestController
@RequestMapping("/api/v1/admin/products/{id}")
@Tag(name = "Admin Stock")
public class AdminStockController {

	private final StockQueryService queryService;

	private final StockAdjustmentService adjustmentService;

	private final InventoryMapper mapper;

	private final AccountEmails accountEmails;

	public AdminStockController(StockQueryService queryService, StockAdjustmentService adjustmentService,
			InventoryMapper mapper, AccountEmails accountEmails) {
		this.queryService = queryService;
		this.adjustmentService = adjustmentService;
		this.mapper = mapper;
		this.accountEmails = accountEmails;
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

	@PostMapping("/stock-movements")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createStockMovement", summary = "Ajustar el stock",
			description = "Aplica el ajuste y registra el movimiento en la misma transacción. El administrador sale del token (sub y email), nunca del cuerpo. Orden de comprobaciones: cuerpo (400) -> producto existe (404) -> versión (409 stale-stock-version) -> stock suficiente (409 insufficient-stock). Sin cabecera Location.")
	@ApiResponse(responseCode = "201", description = "Ajuste aceptado")
	@ApiResponse(responseCode = "400", description = "Cuerpo o identificador no válido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Producto inexistente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Versión desactualizada o stock insuficiente; no se aplica ningún cambio",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public StockAdjustmentResponse createStockMovement(@PathVariable UUID id,
			@Valid @RequestBody StockAdjustmentRequest request, @AuthenticationPrincipal Jwt jwt) {
		AdminRef by = adminFrom(jwt);
		return mapper.toResponse(adjustmentService.adjust(request.toCommand(id, by)));
	}

	@GetMapping("/stock-movements")
	@Operation(operationId = "listStockMovements", summary = "Historial de movimientos",
			description = "Del más reciente al más antiguo (orden fijo, sin sort). Producto sin ajustes => página vacía.")
	@ApiResponse(responseCode = "200", description = "OK")
	@ApiResponse(responseCode = "400", description = "Identificador o parámetros de paginación no válidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Producto inexistente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<StockMovementResponse> listStockMovements(@PathVariable UUID id,
			@Valid @ModelAttribute PageParams params) {
		return PageResponse.from(queryService.history(id, params.toPageRequest()).map(mapper::toResponse));
	}

	/** Identidad del administrador: {@code sub} UUID y correo resuelto desde {@link AccountEmails} (H29). */
	private AdminRef adminFrom(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new AdminTokenException();
		}
		UUID adminId;
		try {
			adminId = UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new AdminTokenException();
		}
		String email = this.accountEmails.findEnabledEmailById(adminId).orElseThrow(AdminTokenException::new);
		return new AdminRef(adminId, email);
	}

}

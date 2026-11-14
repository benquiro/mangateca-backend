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
@Tag(name = "Stock Availability",
		description = "Consulta pública de si los productos publicados tienen existencias. Es una operación anónima de solo lectura que informa disponible o agotado, sin cantidades.")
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
			description = "Operación anónima: no requiere autenticación ni rol. Recibe en `productIds` entre 1 y 100 identificadores de producto, repitiendo el parámetro (`productIds=<id1>&productIds=<id2>`) o separándolos por comas (los repetidos cuentan para el límite) y devuelve, para cada producto publicado, si está disponible (`available` verdadero) o agotado, en el orden de la petición y sin repetir. Los productos inexistentes o no publicados se omiten de la respuesta. No expone cantidades de stock. Responde 400 si `productIds` falta, está vacío, supera los 100 elementos o contiene un valor que no es un UUID.")
	@ApiResponse(responseCode = "200", description = "OK")
	@ApiResponse(responseCode = "400", description = "productIds ausente, vacío, con más de 100 elementos o mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public List<StockAvailabilityResponse> listStockAvailabilities(
			@Valid @ModelAttribute @ParameterObject StockAvailabilityQuery query) {
		return this.service.find(query.productIds()).stream().map(this.mapper::toResponse).toList();
	}

}

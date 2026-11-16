package com.mangateca.api.catalog.web;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.catalog.application.query.CatalogReads;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Recuentos públicos de productos por género, autor, editorial y serie. */
@RestController
@RequestMapping("/api/v1/product-facets")
@Tag(name = "Products",
		description = "Consulta pública del catálogo de productos publicados (mangas, libros y cómics): listado con búsqueda, filtros y orden, y detalle de un producto. Son operaciones anónimas de solo lectura.")
public class ProductFacetController {

	private final CatalogReads reads;

	private final CatalogMapper mapper;

	public ProductFacetController(CatalogReads reads, CatalogMapper mapper) {
		this.reads = reads;
		this.mapper = mapper;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "getProductFacets",
			summary = "Recuentos de productos publicados por género, autor, editorial y serie",
			description = "Operación anónima: no requiere autenticación ni rol. Acepta los mismos filtros que `listProducts` (sin `page`, `size` ni `sort`). Cada grupo (`genres`, `authors`, `publishers`, `series`) se cuenta con todos los filtros activos salvo el suyo, así que cada opción muestra cuántos productos habría al elegirla; `total` usa todos los filtros y coincide con `page.totalElements` de `listProducts`. Cada grupo devuelve como máximo 50 opciones, ordenadas por `count` descendente, luego `name` e `id`; si el filtro del propio grupo está activo y su opción quedaría fuera de las 50 primeras, ocupa el último puesto. Solo cuenta productos publicados y los grupos sin productos no aparecen.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Recuentos"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public ProductFacetsResponse facets(@Valid @ModelAttribute ProductFacetRequest request) {
		return this.mapper.toFacets(this.reads.facets(request.toCriteria()));
	}

}

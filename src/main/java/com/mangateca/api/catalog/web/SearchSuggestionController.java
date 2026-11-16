package com.mangateca.api.catalog.web;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.catalog.application.query.SearchSuggestionService;
import com.mangateca.api.catalog.application.query.SearchSuggestions;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Sugerencias públicas de búsqueda: títulos, autores y series que empiezan por el texto. */
@RestController
@RequestMapping("/api/v1/search-suggestions")
@Tag(name = "Products",
		description = "Consulta pública del catálogo de productos publicados (mangas, libros y cómics): listado con búsqueda, filtros y orden, y detalle de un producto. Son operaciones anónimas de solo lectura.")
public class SearchSuggestionController {

	private final SearchSuggestionService service;

	private final CatalogMapper mapper;

	public SearchSuggestionController(SearchSuggestionService service, CatalogMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "getSearchSuggestions",
			summary = "Sugerencias de búsqueda por prefijo de palabra, sin distinguir mayúsculas ni tildes",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve hasta 5 títulos publicados (del más reciente al más antiguo), 5 autores y 5 series (por nombre) cuyas palabras empiezan por las del texto `q`; autores y series solo si tienen algún producto publicado. Con menos de 2 caracteres útiles devuelve las tres listas vacías. Aplica el límite general de solicitudes por IP (429).",
			responses = {
					@ApiResponse(responseCode = "200", description = "Sugerencias",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									schema = @Schema(implementation = SearchSuggestionsResponse.class))),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public SearchSuggestionsResponse suggest(@Valid @ModelAttribute SearchSuggestionRequest request) {
		SearchSuggestions suggestions = this.service.suggest(request.q());
		return this.mapper.toSuggestions(suggestions);
	}

}

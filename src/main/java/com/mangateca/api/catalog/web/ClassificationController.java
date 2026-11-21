package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.application.query.CatalogReads;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lectura pública de clasificaciones (géneros, autores, editoriales) con productos publicados. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Classifications",
		description = "Consulta pública de las clasificaciones del catálogo: géneros, autores y editoriales que tienen al menos un producto publicado. Son operaciones anónimas de solo lectura; sus identificadores sirven de filtro al listar productos.")
public class ClassificationController {

	private final CatalogReads reads;

	private final CatalogMapper mapper;

	public ClassificationController(CatalogReads reads, CatalogMapper mapper) {
		this.reads = reads;
		this.mapper = mapper;
	}

	@GetMapping("/genres")
	@SecurityRequirements
	@Operation(operationId = "listGenres", summary = "Géneros con al menos un producto publicado, en orden alfabético",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve los géneros que tienen al menos un producto publicado, ordenados alfabéticamente por nombre; cada elemento trae su `id`, que sirve como filtro `genreId` en `listProducts`. Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de genres"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<NamedResponse> genres(@Valid @ModelAttribute PageParams params) {
		return PageResponse.from(this.reads.genres(params.toPageRequest()).map(this.mapper::toNamed));
	}

	@GetMapping("/authors")
	@SecurityRequirements
	@Operation(operationId = "listAuthors", summary = "Autores con al menos un producto publicado, en orden alfabético",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve los autores que tienen al menos un producto publicado, ordenados alfabéticamente por nombre; cada elemento trae su `id`, que sirve como filtro `authorId` en `listProducts`. `q` (hasta 100 caracteres, sin distinguir mayúsculas ni tildes) limita a los autores cuyo nombre lo contiene. Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de authors"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<NamedResponse> authors(@Valid @ModelAttribute PageParams params,
			@Valid @ModelAttribute ClassificationSearchRequest filter) {
		return PageResponse.from(this.reads.authors(filter.q(), params.toPageRequest()).map(this.mapper::toNamed));
	}

	@GetMapping("/publishers")
	@SecurityRequirements
	@Operation(operationId = "listPublishers", summary = "Editoriales con al menos un producto publicado, en orden alfabético",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve las editoriales que tienen al menos un producto publicado, ordenadas alfabéticamente por nombre; cada elemento trae su `id`, que sirve como filtro `publisherId` en `listProducts`. `q` (hasta 100 caracteres, sin distinguir mayúsculas ni tildes) limita a las editoriales cuyo nombre lo contiene. Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de publishers"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<NamedResponse> publishers(@Valid @ModelAttribute PageParams params,
			@Valid @ModelAttribute ClassificationSearchRequest filter) {
		return PageResponse.from(this.reads.publishers(filter.q(), params.toPageRequest()).map(this.mapper::toNamed));
	}

	@GetMapping("/authors/{id}")
	@SecurityRequirements
	@Operation(operationId = "getAuthor", summary = "Ficha pública de un autor",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve nombre, biografía e imagen (nulas si no se han completado) y el número de títulos publicados; un autor inexistente responde 404.",
			responses = { @ApiResponse(responseCode = "200", description = "Ficha del autor",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									schema = @Schema(implementation = AuthorProfileResponse.class))),
					@ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))),
					@ApiResponse(responseCode = "404", description = "Autor inexistente",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public AuthorProfileResponse author(@PathVariable UUID id) {
		return this.mapper.toProfile(this.reads.authorProfile(id));
	}

	@GetMapping("/publishers/{id}")
	@SecurityRequirements
	@Operation(operationId = "getPublisher", summary = "Ficha pública de una editorial",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve nombre, descripción e imagen (nulas si no se han completado) y el número de títulos publicados; una editorial inexistente responde 404.",
			responses = { @ApiResponse(responseCode = "200", description = "Ficha de la editorial",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									schema = @Schema(implementation = PublisherProfileResponse.class))),
					@ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))),
					@ApiResponse(responseCode = "404", description = "Editorial inexistente",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PublisherProfileResponse publisher(@PathVariable UUID id) {
		return this.mapper.toProfile(this.reads.publisherProfile(id));
	}

}

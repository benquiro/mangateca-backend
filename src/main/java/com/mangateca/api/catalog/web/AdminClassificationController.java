package com.mangateca.api.catalog.web;

import java.util.UUID;

import com.mangateca.api.catalog.application.admin.ClassificationAdminService;
import com.mangateca.api.catalog.application.admin.ClassificationProfileService;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.Publisher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Gestión administrativa de autores, editoriales y géneros. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin Classifications")
public class AdminClassificationController {

	private final ClassificationAdminService service;

	private final ClassificationProfileService profiles;

	private final CatalogMapper mapper;

	public AdminClassificationController(ClassificationAdminService service, ClassificationProfileService profiles,
			CatalogMapper mapper) {
		this.service = service;
		this.profiles = profiles;
		this.mapper = mapper;
	}

	@GetMapping("/authors")
	@Operation(operationId = "adminListAuthors", summary = "Todos los autores, en orden alfabético (nombre, id)")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	public PageResponse<AdminClassificationResponse> listAuthors(@Valid @ModelAttribute PageParams params,
			@Valid @ModelAttribute AdminClassificationSearchRequest filter) {
		return PageResponse.from(this.service.listAuthorViews(filter.q(), params.toPageRequest())
			.map(this.mapper::toAdminClassification));
	}

	@PostMapping("/authors")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "adminCreateAuthor", summary = "Crear un autor (el nombre puede repetirse)")
	@AdminErrorResponses
	public AdminClassificationResponse createAuthor(@Valid @RequestBody AdminNameRequest request) {
		Author author = this.service.createAuthor(request.name());
		return new AdminClassificationResponse(author.getId(), author.getName(), 0L);
	}

	@GetMapping("/authors/{id}")
	@Operation(operationId = "adminGetAuthor", summary = "Detalle de un autor")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminClassificationResponse getAuthor(@PathVariable UUID id) {
		return this.mapper.toAdminClassification(this.service.getAuthorView(id));
	}

	@PutMapping("/authors/{id}")
	@Operation(operationId = "adminRenameAuthor", summary = "Renombrar un autor")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminClassificationResponse updateAuthor(@PathVariable UUID id,
			@Valid @RequestBody AdminNameRequest request) {
		return this.mapper.toAdminClassification(this.service.renameAuthorView(id, request.name()));
	}

	@DeleteMapping("/authors/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "adminDeleteAuthor", summary = "Eliminar un autor que ningún producto usa")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Clasificación en uso por algún producto (classification-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void deleteAuthor(@PathVariable UUID id) {
		this.service.deleteAuthor(id);
	}

	@GetMapping("/publishers")
	@Operation(operationId = "adminListPublishers", summary = "Todas las editoriales, en orden alfabético (nombre, id)")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	public PageResponse<AdminClassificationResponse> listPublishers(@Valid @ModelAttribute PageParams params,
			@Valid @ModelAttribute AdminClassificationSearchRequest filter) {
		return PageResponse.from(this.service.listPublisherViews(filter.q(), params.toPageRequest())
			.map(this.mapper::toAdminClassification));
	}

	@PostMapping("/publishers")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "adminCreatePublisher", summary = "Crear una editorial (nombre único)")
	@AdminErrorResponses
	@ApiResponse(responseCode = "409", description = "Nombre de clasificación ya en uso (classification-name-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminClassificationResponse createPublisher(@Valid @RequestBody AdminNameRequest request) {
		Publisher publisher = this.service.createPublisher(request.name());
		return new AdminClassificationResponse(publisher.getId(), publisher.getName(), 0L);
	}

	@GetMapping("/publishers/{id}")
	@Operation(operationId = "adminGetPublisher", summary = "Detalle de una editorial")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminClassificationResponse getPublisher(@PathVariable UUID id) {
		return this.mapper.toAdminClassification(this.service.getPublisherView(id));
	}

	@PutMapping("/publishers/{id}")
	@Operation(operationId = "adminRenamePublisher", summary = "Renombrar una editorial")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Nombre de clasificación ya en uso (classification-name-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminClassificationResponse updatePublisher(@PathVariable UUID id,
			@Valid @RequestBody AdminNameRequest request) {
		return this.mapper.toAdminClassification(this.service.renamePublisherView(id, request.name()));
	}

	@DeleteMapping("/publishers/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "adminDeletePublisher", summary = "Eliminar una editorial que ningún producto usa")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Clasificación en uso por algún producto (classification-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void deletePublisher(@PathVariable UUID id) {
		this.service.deletePublisher(id);
	}

	@GetMapping("/genres")
	@Operation(operationId = "adminListGenres", summary = "Todos los géneros, en orden alfabético (nombre, id)")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	public PageResponse<AdminClassificationResponse> listGenres(@Valid @ModelAttribute PageParams params,
			@Valid @ModelAttribute AdminClassificationSearchRequest filter) {
		return PageResponse.from(this.service.listGenreViews(filter.q(), params.toPageRequest())
			.map(this.mapper::toAdminClassification));
	}

	@PostMapping("/genres")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "adminCreateGenre", summary = "Crear un género (nombre único, máx. 100)")
	@AdminErrorResponses
	@ApiResponse(responseCode = "409", description = "Nombre de clasificación ya en uso (classification-name-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminClassificationResponse createGenre(@Valid @RequestBody AdminGenreRequest request) {
		Genre genre = this.service.createGenre(request.name());
		return new AdminClassificationResponse(genre.getId(), genre.getName(), 0L);
	}

	@GetMapping("/genres/{id}")
	@Operation(operationId = "adminGetGenre", summary = "Detalle de un género")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminClassificationResponse getGenre(@PathVariable UUID id) {
		return this.mapper.toAdminClassification(this.service.getGenreView(id));
	}

	@PutMapping("/genres/{id}")
	@Operation(operationId = "adminRenameGenre", summary = "Renombrar un género")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Nombre de clasificación ya en uso (classification-name-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminClassificationResponse updateGenre(@PathVariable UUID id,
			@Valid @RequestBody AdminGenreRequest request) {
		return this.mapper.toAdminClassification(this.service.renameGenreView(id, request.name()));
	}

	@DeleteMapping("/genres/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "adminDeleteGenre", summary = "Eliminar un género que ningún producto usa")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Clasificación en uso por algún producto (classification-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void deleteGenre(@PathVariable UUID id) {
		this.service.deleteGenre(id);
	}

	@PutMapping("/authors/{id}/profile")
	@Operation(operationId = "updateAuthorProfile", summary = "Editar la ficha pública de un autor",
			description = "Reemplaza biografía (hasta 2.000 caracteres) e imagen (https) de la ficha; `null` u omitir un campo lo borra. El nombre no cambia y el `PUT /admin/authors/{id}` de renombrado no toca la ficha.")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AuthorProfileResponse updateAuthorProfile(@PathVariable UUID id,
			@Valid @RequestBody AdminAuthorProfileRequest request) {
		return this.mapper.toProfile(this.profiles.updateAuthorProfile(id, request.biography(), request.imageUrl()));
	}

	@PutMapping("/publishers/{id}/profile")
	@Operation(operationId = "updatePublisherProfile", summary = "Editar la ficha pública de una editorial",
			description = "Reemplaza descripción (hasta 2.000 caracteres) e imagen (https) de la ficha; `null` u omitir un campo lo borra. El nombre no cambia y el `PUT /admin/publishers/{id}` de renombrado no toca la ficha.")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public PublisherProfileResponse updatePublisherProfile(@PathVariable UUID id,
			@Valid @RequestBody AdminPublisherProfileRequest request) {
		return this.mapper
			.toProfile(this.profiles.updatePublisherProfile(id, request.description(), request.imageUrl()));
	}

}

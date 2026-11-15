package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.application.admin.ClassificationAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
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

/** Gestión administrativa de series. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin Series")
public class AdminSeriesController {

	private final ClassificationAdminService service;

	private final CatalogMapper mapper;

	public AdminSeriesController(ClassificationAdminService service, CatalogMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping("/series")
	@Operation(operationId = "adminListSeries", summary = "Todas las series (con o sin volúmenes publicados), en orden alfabético")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	public PageResponse<SeriesResponse> listSeries(@Valid @ModelAttribute PageParams params) {
		return PageResponse.from(this.service.listSeries(params.toPageRequest()).map(this.mapper::toSeries));
	}

	@PostMapping("/series")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "adminCreateSeries", summary = "Crear una serie (nombre único, descripción obligatoria)")
	@AdminErrorResponses
	@ApiResponse(responseCode = "409", description = "Nombre de clasificación ya en uso (classification-name-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public SeriesResponse createSeries(@Valid @RequestBody AdminSeriesRequest request) {
		return this.mapper.toSeries(this.service.createSeries(request.name(), request.description()));
	}

	@GetMapping("/series/{id}")
	@Operation(operationId = "adminGetSeries", summary = "Detalle administrativo de una serie, aunque no tenga volúmenes publicados")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public SeriesResponse getSeries(@PathVariable UUID id) {
		return this.mapper.toSeries(this.service.getSeries(id));
	}

	@PutMapping("/series/{id}")
	@Operation(operationId = "adminUpdateSeries", summary = "Cambiar nombre y descripción de una serie")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Nombre de clasificación ya en uso (classification-name-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public SeriesResponse updateSeries(@PathVariable UUID id, @Valid @RequestBody AdminSeriesRequest request) {
		return this.mapper.toSeries(this.service.updateSeries(id, request.name(), request.description()));
	}

	@DeleteMapping("/series/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "adminDeleteSeries", summary = "Eliminar una serie que ningún producto usa")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Clasificación en uso por algún producto (classification-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void deleteSeries(@PathVariable UUID id) {
		this.service.deleteSeries(id);
	}

}

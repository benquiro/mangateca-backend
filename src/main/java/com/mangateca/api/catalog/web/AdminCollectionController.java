package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.Map;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.catalog.application.admin.CollectionAdminService;
import com.mangateca.api.catalog.domain.CollectionStatus;

import io.swagger.v3.oas.annotations.Operation;
import com.mangateca.api.catalog.application.admin.CollectionAdminService.CollectionStats;
import com.mangateca.api.catalog.domain.Collection;
import org.springframework.data.domain.Page;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Gestión administrativa de las colecciones editoriales. */
@RestController
@RequestMapping("/api/v1/admin/collections")
@Tag(name = "Admin Collections")
public class AdminCollectionController {

	private final CollectionAdminService service;

	private final CatalogMapper mapper;

	public AdminCollectionController(CollectionAdminService service, CatalogMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "listAdminCollections", summary = "Todas las colecciones por posición y slug, con filtro opcional por estado",
			description = "Incluye borradores y publicadas, sin su lista de productos. `status` (`DRAFT` o `PUBLISHED`) filtra por estado.")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	public PageResponse<AdminCollectionResponse> list(@RequestParam(required = false) CollectionStatus status,
			@Valid @ModelAttribute PageParams params) {
		Page<Collection> page = this.service.list(status, params.toPageRequest());
		Map<UUID, CollectionStats> stats = this.service.statsOf(page.map(Collection::getId).getContent());
		return PageResponse.from(page.map(c -> this.mapper.toAdmin(c, stats.getOrDefault(c.getId(), CollectionStats.EMPTY))));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createCollection", summary = "Crear una colección en borrador",
			description = "Nace en `DRAFT` y sin productos. El `slug` debe ser único (409 `collection-slug-taken`).")
	@AdminErrorResponses
	@ApiResponse(responseCode = "409", description = "Identificador legible ya usado (collection-slug-taken)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminCollectionResponse create(@Valid @RequestBody AdminCollectionRequest request) {
		return admin(this.service.create(request.slug(), request.title(), request.description(), request.imageUrl(),
				request.position()));
	}

	@GetMapping("/{id}")
	@Operation(operationId = "getAdminCollection", summary = "Colección con todos sus productos, de cualquier estado")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminCollectionDetailResponse get(@PathVariable UUID id) {
		return this.mapper.toAdminDetail(this.service.get(id));
	}

	@PutMapping("/{id}")
	@Operation(operationId = "updateCollection", summary = "Reemplazar los datos de una colección",
			description = "Reemplaza slug, título, descripción, imagen y posición; no toca el estado ni los productos.")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Identificador legible ya usado (collection-slug-taken)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminCollectionResponse update(@PathVariable UUID id, @Valid @RequestBody AdminCollectionRequest request) {
		return admin(this.service.update(id, request.slug(), request.title(), request.description(),
				request.imageUrl(), request.position()));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "deleteCollection", summary = "Eliminar una colección y su lista de productos")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public void delete(@PathVariable UUID id) {
		this.service.delete(id);
	}

	@PutMapping("/{id}/position")
	@Operation(operationId = "moveCollection", summary = "Mover una colección a una posición",
			description = "Una sola operación atómica: si otra colección ocupa la posición pedida, esa y las siguientes suben un puesto, de modo que `position` es siempre única. Mover a la posición que ya tiene no cambia nada. Los cambios simultáneos se serializan.")
	@ApiResponse(responseCode = "200", description = "Colección movida")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminCollectionResponse move(@PathVariable UUID id,
			@Valid @RequestBody AdminCollectionPositionRequest request) {
		return admin(this.service.move(id, request.position()));
	}

	@PutMapping("/{id}/status")
	@Operation(operationId = "updateCollectionStatus", summary = "Publicar o retirar una colección",
			description = "`PUBLISHED` la hace visible públicamente (409 `collection-without-products` si no tiene productos); `DRAFT` la retira. Repetir el estado actual no cambia nada.")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminCollectionResponse updateStatus(@PathVariable UUID id,
			@Valid @RequestBody AdminCollectionStatusRequest request) {
		return admin(this.service.changeStatus(id, request.status()));
	}

	@PutMapping("/{id}/products")
	@Operation(operationId = "replaceCollectionProducts", summary = "Reemplazar la lista ordenada de productos",
			description = "Reemplaza la lista completa: hasta 50 ids, sin repetidos y existentes (400 por campo). Admite productos de cualquier estado; solo los publicados se muestran al público. Devuelve la lista tal como quedó guardada.")
	@ApiResponse(responseCode = "200", description = "OK",
			content = @Content(mediaType = "application/json",
					array = @ArraySchema(schema = @Schema(implementation = AdminCollectionProductResponse.class))))
	@AdminErrorResponses
	@AdminNotFoundResponse
	public List<AdminCollectionProductResponse> replaceProducts(@PathVariable UUID id,
			@Valid @RequestBody AdminCollectionProductsRequest request) {
		return this.service.replaceProducts(id, request.productIds()).stream().map(this.mapper::toAdminProduct).toList();
	}

	private AdminCollectionResponse admin(Collection collection) {
		return this.mapper.toAdmin(collection,
				this.service.statsOf(List.of(collection.getId())).getOrDefault(collection.getId(), CollectionStats.EMPTY));
	}

}

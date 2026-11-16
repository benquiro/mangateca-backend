package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.application.admin.ProductAdmin;
import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.application.admin.ProductImageAdminService;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.identity.AccountEmails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.groups.Default;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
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

/** Operaciones administrativas sobre productos. */
@RestController
@RequestMapping("/api/v1/admin/products")
@Tag(name = "Admin Products")
public class AdminProductController {

	private final ProductAdminService service;

	private final CatalogMapper mapper;

	private final AccountEmails accountEmails;

	private final ProductImageAdminService imageService;

	public AdminProductController(ProductAdminService service, ProductImageAdminService imageService, CatalogMapper mapper,
			AccountEmails accountEmails) {
		this.service = service;
		this.imageService = imageService;
		this.mapper = mapper;
		this.accountEmails = accountEmails;
	}

	@GetMapping
	@Operation(operationId = "adminListProducts", summary = "Listar productos de todos los estados",
			description = "Requiere rol `ADMIN`. Lista productos en cualquier estado (`DRAFT`, `PUBLISHED`, `UNPUBLISHED`), filtrables opcionalmente por `status` y los mismos criterios de `listProducts`. `q` aplica las mismas reglas de coincidencia literal sobre título, autores, nombre de la serie (parcial) y sinopsis (palabra completa) o ISBN exacto (con o sin guiones), sin tolerancia a errores de escritura; admite además `sort=stock` y `sort=status` (con `,asc` o `,desc`); sin `sort`, conserva el orden por defecto `createdAt,desc`.")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	public PageResponse<AdminProductSummaryResponse> list(@Valid @ModelAttribute AdminProductSearchRequest request,
			@RequestParam(required = false) @Nullable PublicationStatus status) {
		return PageResponse.from(this.service.listViews(request.toCriteria(), status, request.toPageable())
			.map(this.mapper::toAdminSummary));
	}

	@GetMapping("/{id}")
	@Operation(operationId = "adminGetProduct", summary = "Obtener el detalle administrativo de un producto")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public AdminProductDetailResponse get(@PathVariable UUID id) {
		return this.mapper.toAdminDetail(this.service.getView(id));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "adminCreateProduct", summary = "Crear un producto en DRAFT")
	@AdminErrorResponses
	@ApiResponse(responseCode = "409", description = "ISBN o número de volumen ya usados (isbn-already-in-use, volume-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminProductDetailResponse create(@Valid @RequestBody AdminProductRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		return this.mapper.toAdminDetail(this.service.createView(request.toCommand(), adminFrom(jwt)));
	}

	@PutMapping("/{id}")
	@Operation(operationId = "adminReplaceProduct", summary = "Reemplazar un producto con control de versión")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Versión desactualizada, ISBN o volumen duplicados (stale-version, isbn-already-in-use, volume-already-in-use)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminProductDetailResponse replace(@PathVariable UUID id,
			@Validated({ Default.class, AdminProductRequest.OnReplace.class }) @RequestBody AdminProductRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		Long version = request.version();
		return this.mapper.toAdminDetail(
				this.service.replaceView(id, Objects.requireNonNull(version), request.toCommand(), adminFrom(jwt)));
	}

	@PutMapping("/{id}/images")
	@Operation(operationId = "replaceProductImages", summary = "Reemplazar la galería de imágenes de un producto",
			description = "Sustituye la galería completa (0 a 10 imágenes, en el orden enviado; `[]` la vacía). Cada `url` debe ser https y cada `altText` no vacío, de hasta 300 caracteres (400 por campo). Devuelve la galería guardada; la ficha pública la sirve en `images`.")
	@ApiResponse(responseCode = "200", description = "Galería guardada, en orden")
	@AdminErrorResponses
	@AdminNotFoundResponse
	public List<ProductImageResponse> replaceImages(@PathVariable UUID id,
			@Valid @RequestBody AdminProductImagesRequest request) {
		return this.imageService.replace(id, request.toInputs())
			.stream()
			.map(image -> new ProductImageResponse(image.url(), image.altText()))
			.toList();
	}

	@PutMapping("/{id}/status")
	@Operation(operationId = "adminChangeProductStatus", summary = "Cambiar el estado de publicación de un producto")
	@ApiResponse(responseCode = "200", description = "OK")
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Versión desactualizada o transición no permitida (stale-version, status-transition-not-allowed)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminProductDetailResponse changeStatus(@PathVariable UUID id,
			@Valid @RequestBody AdminProductStatusRequest request, @AuthenticationPrincipal Jwt jwt) {
		return this.mapper.toAdminDetail(this.service.changeStatusView(id, request.status(),
				Objects.requireNonNull(request.version()), adminFrom(jwt)));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "adminDeleteProduct", summary = "Eliminar un producto en DRAFT",
			parameters = @Parameter(name = "version", in = ParameterIn.QUERY, required = true,
					description = "Versión vigente del producto. Omitirla produce 400 con `errors[].field = version`.",
					schema = @Schema(type = "integer", format = "int64", minimum = "0")))
	@AdminErrorResponses
	@AdminNotFoundResponse
	@ApiResponse(responseCode = "409", description = "Versión desactualizada o producto no eliminable (stale-version, product-not-deletable)",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void delete(@PathVariable UUID id, @Parameter(hidden = true) @Valid @ModelAttribute AdminVersionParam params,
			@AuthenticationPrincipal Jwt jwt) {
		this.service.delete(id, Objects.requireNonNull(params.version()), adminFrom(jwt));
	}

	/** Identidad del administrador: {@code sub} UUID y correo resuelto desde {@link AccountEmails} (H29). */
	private ProductAdmin adminFrom(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new CatalogAdminTokenException();
		}
		UUID adminId;
		try {
			adminId = UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new CatalogAdminTokenException();
		}
		String email = this.accountEmails.findEnabledEmailById(adminId).orElseThrow(CatalogAdminTokenException::new);
		return new ProductAdmin(adminId, email);
	}

}

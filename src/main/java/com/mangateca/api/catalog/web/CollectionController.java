package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.application.query.CatalogReads;
import com.mangateca.api.catalog.application.query.CollectionDetails;
import com.mangateca.api.catalog.application.query.ProductCard;
import com.mangateca.api.catalog.application.query.StockStatus;
import com.mangateca.api.catalog.application.query.ProductPricing;
import com.mangateca.api.catalog.domain.Collection;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Lectura pública de las colecciones editoriales publicadas. */
@RestController
@RequestMapping("/api/v1/collections")
@Tag(name = "Collections",
		description = "Consulta pública de las colecciones editoriales (listas ordenadas de productos destacados). Son operaciones anónimas de solo lectura.")
public class CollectionController {

	private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

	private final CatalogReads reads;

	private final CatalogMapper mapper;

	private final ProductPricing pricing;

	public CollectionController(CatalogReads reads, CatalogMapper mapper, ProductPricing pricing) {
		this.reads = reads;
		this.mapper = mapper;
		this.pricing = pricing;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "listCollections", summary = "Colecciones publicadas por posición y luego por slug",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve las colecciones publicadas, sin sus productos, ordenadas por `position` y, a igual posición, por `slug`. Las colecciones en borrador no aparecen. Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de colecciones"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<CollectionSummaryResponse> list(@Valid @ModelAttribute PageParams params) {
		return PageResponse.from(this.reads.collections(params.toPageRequest()).map(this.mapper::toSummary));
	}

	@GetMapping("/{slug}")
	@SecurityRequirements
	@Operation(operationId = "getCollection", summary = "Colección publicada con sus productos publicados, en orden",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve título, descripción, imagen y los productos publicados de la colección en el orden fijado por el administrador (hasta 50), con el mismo resumen que `listProducts`; un producto retirado de la publicación no aparece y vuelve al republicarse. Responde 404 si la colección no existe o está en borrador.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Colección",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									schema = @Schema(implementation = CollectionResponse.class))),
					@ApiResponse(responseCode = "404", description = "Colección no encontrada",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public CollectionResponse get(@PathVariable String slug) {
		if (slug.length() > Collection.SLUG_MAX_LENGTH || !SLUG.matcher(slug).matches()) {
			throw new CatalogNotFoundException();
		}
		CollectionDetails details = this.reads.collection(slug);
		List<UUID> ids = details.products().stream().map(ProductCard::id).toList();
		Map<UUID, ProductRating> ratings = this.reads.ratingsOf(ids);
		Map<UUID, StockStatus> stock = this.reads.stockOf(ids);
		List<ProductSummaryResponse> products = details.products()
			.stream()
			.map(card -> this.mapper.toSummary(card, ratings.getOrDefault(card.id(), ProductRating.empty()),
					stock.getOrDefault(card.id(), StockStatus.OUT_OF_STOCK), this.pricing))
			.toList();
		return this.mapper.toCollection(details, products);
	}

}

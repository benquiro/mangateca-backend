package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.CatalogPage;
import com.mangateca.api.catalog.application.CatalogReads;
import com.mangateca.api.catalog.application.ProductCard;
import com.mangateca.api.catalog.application.ProductDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lectura pública del catálogo de productos. */
@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "Products")
public class ProductController {

	private final CatalogReads reads;

	private final CatalogMapper mapper;

	public ProductController(CatalogReads reads, CatalogMapper mapper) {
		this.reads = reads;
		this.mapper = mapper;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "listProducts", summary = "Listar, buscar y filtrar productos publicados",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de productos"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<ProductSummaryResponse> list(@Valid @ModelAttribute ProductSearchRequest request) {
		CatalogPage<ProductCard> page = this.reads.searchProducts(request.toCriteria(), request.toPageable());
		Map<UUID, ProductRating> ratings = this.reads.ratingsOf(page.content().stream().map(ProductCard::id).toList());
		return PageResponse.from(page.map(card -> this.mapper.toSummary(card,
				ratings.getOrDefault(card.id(), ProductRating.empty()))));
	}

	@GetMapping("/{id}")
	@SecurityRequirements
	@Operation(operationId = "getProduct", summary = "Detalle de un producto publicado",
			responses = {
					@ApiResponse(responseCode = "200", description = "Detalle del producto",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									schema = @Schema(implementation = ProductDetailResponse.class))),
					@ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))),
					@ApiResponse(responseCode = "404", description = "Producto no encontrado",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public ProductDetailResponse get(@PathVariable UUID id) {
		ProductDetails product = this.reads.product(id);
		ProductRating rating = this.reads.ratingsOf(Set.of(id)).getOrDefault(id, ProductRating.empty());
		return this.mapper.toDetail(product, rating);
	}

}

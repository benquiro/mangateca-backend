package com.mangateca.api.catalog.web;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.query.CatalogPage;
import com.mangateca.api.catalog.application.query.CatalogReads;
import com.mangateca.api.catalog.application.query.ProductCard;
import com.mangateca.api.catalog.application.query.StockStatus;
import com.mangateca.api.catalog.application.query.ProductPricing;
import com.mangateca.api.catalog.application.query.SeriesView;
import com.mangateca.api.catalog.domain.SeriesSearchCriteria;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lectura pública de series y de sus volúmenes publicados. */
@RestController
@RequestMapping("/api/v1/series")
@Tag(name = "Series",
		description = "Consulta pública de las series (sagas de varios volúmenes) y de sus volúmenes publicados. Son operaciones anónimas de solo lectura.")
public class SeriesController {

	private final CatalogReads reads;

	private final CatalogMapper mapper;

	private final ProductPricing pricing;

	private final Clock clock;

	public SeriesController(CatalogReads reads, CatalogMapper mapper, ProductPricing pricing, Clock clock) {
		this.clock = clock;
		this.pricing = pricing;
		this.reads = reads;
		this.mapper = mapper;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "listSeries", summary = "Series con al menos un volumen publicado, en orden alfabético",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve las series que tienen al menos un volumen publicado, ordenadas alfabéticamente por nombre, con su `id`, nombre, descripción y metadatos agregados de sus volúmenes publicados (`type`, `genres`, `authors`, `publisher`, `volumeCount`, `coverUrl` del primer tomo y `nextVolume`); admite filtros opcionales `type`, `genreId`, `authorId`, `publisherId` y `q`. Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de series"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<SeriesResponse> list(@Valid @ModelAttribute PageParams params,
			@Valid @ModelAttribute SeriesSearchRequest filter) {
		SeriesSearchCriteria criteria = filter.toCriteria();
		CatalogPage<SeriesView> page = criteria.isEmpty() ? this.reads.seriesPage(params.toPageRequest())
				: this.reads.seriesPage(criteria, params.toPageRequest());
		LocalDate today = LocalDate.now(this.clock);
		return PageResponse.from(page.map(s -> this.mapper.toSeries(s, today)));
	}

	@GetMapping("/{id}")
	@SecurityRequirements
	@Operation(operationId = "getSeries", summary = "Detalle de una serie con volúmenes publicados",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve el `id`, el nombre, la descripción y los metadatos agregados (`type`, `genres`, `authors`, `publisher`, `volumeCount`, `coverUrl` del primer tomo y `nextVolume`) de una serie que tiene al menos un volumen publicado. Responde 404 si la serie no existe o no tiene volúmenes publicados, y 400 si el identificador no es un UUID.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Detalle de la serie",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									schema = @Schema(implementation = SeriesResponse.class))),
					@ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))),
					@ApiResponse(responseCode = "404", description = "Serie no encontrada",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public SeriesResponse get(@PathVariable UUID id) {
		return this.mapper.toSeries(this.reads.series(id), LocalDate.now(this.clock));
	}

	@GetMapping("/{id}/volumes")
	@SecurityRequirements
	@Operation(operationId = "listSeriesVolumes", summary = "Volúmenes publicados de una serie, por número de volumen",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve los productos publicados que pertenecen a la serie, ordenados por número de volumen (`volumeNumber`, de menor a mayor por defecto o `sort=volumeNumber,desc`), opcionalmente filtrados por disponibilidad (`available=true`), con el mismo resumen que `listProducts`. Responde 404 si la serie no existe o no tiene volúmenes publicados. Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de volúmenes"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))),
					@ApiResponse(responseCode = "404", description = "Serie no encontrada",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<ProductSummaryResponse> volumes(@PathVariable UUID id,
			@Valid @ModelAttribute PageParams params, @Valid @ModelAttribute SeriesVolumesRequest filter) {
		CatalogPage<ProductCard> page = filter.isDefault() ? this.reads.volumes(id, params.toPageRequest())
				: this.reads.volumes(id, filter.available(), filter.toPageable(params));
		Map<UUID, ProductRating> ratings = this.reads.ratingsOf(page.content().stream().map(ProductCard::id).toList());
		Map<UUID, StockStatus> stock = this.reads.stockOf(page.content().stream().map(ProductCard::id).toList());
		return PageResponse.from(page.map(card -> this.mapper.toSummary(card,
				ratings.getOrDefault(card.id(), ProductRating.empty()),
				stock.getOrDefault(card.id(), StockStatus.OUT_OF_STOCK), this.pricing)));
	}

}

package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.query.CatalogPage;
import com.mangateca.api.catalog.application.query.CatalogReads;
import com.mangateca.api.catalog.application.query.ProductCard;
import com.mangateca.api.catalog.application.query.StockStatus;
import com.mangateca.api.catalog.application.query.ProductPricing;
import com.mangateca.api.catalog.application.query.ProductDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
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
@Tag(name = "Products",
		description = "Consulta pública del catálogo de productos publicados (mangas, libros y cómics): listado con búsqueda, filtros y orden, y detalle de un producto. Son operaciones anónimas de solo lectura.")
public class ProductController {

	private final CatalogReads reads;

	private final CatalogMapper mapper;

	private final ProductPricing pricing;

	public ProductController(CatalogReads reads, CatalogMapper mapper, ProductPricing pricing) {
		this.pricing = pricing;
		this.reads = reads;
		this.mapper = mapper;
	}

	@GetMapping
	@SecurityRequirements
	@Operation(operationId = "listProducts", summary = "Listar, buscar y filtrar productos publicados",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve una página de resumen de los productos publicados (título, tipo, autores, precio en CLP, portada, serie, número de volumen y valoración). Filtros combinables, todos opcionales: `q` (texto literal de hasta 100 caracteres; en blanco se ignora: todas las palabras deben aparecer, sin distinguir mayúsculas ni tildes, en el título, en el nombre de algún autor o de la serie —coincidencia parcial— o en la sinopsis —palabra completa—, o bien coincidir exactamente con el ISBN con o sin guiones; si ningún producto coincide con los filtros aplicados, devuelve los productos publicados cuyo título se parezca tolerando hasta una letra cambiada, añadida u omitida en palabras de 4 o más letras, cumpliendo también los filtros), `type` (`MANGA`, `LIBRO` o `COMIC`), `genreId`, `authorId`, `publisherId` y `seriesId` (identificadores obtenidos con `listGenres`, `listAuthors`, `listPublishers` y `listSeries`), y `minPrice` y `maxPrice` (precio en CLP, enteros mayores que 0, con `minPrice` menor o igual que `maxPrice`). `sort` admite `relevance` (o `relevance,desc`), `title`, `price`, `publicationDate` o `createdAt` (fecha de primera publicación); las cuatro últimas admiten `,asc` o `,desc` (ascendente sin sufijo); `bestSelling` (unidades vendidas en órdenes pagadas de los últimos 30 días) y `rating` (valoración media de mejor a peor; con menos de 3 reseñas visibles va después) admiten solo `,desc` y desempatan por primera publicación descendente e `id`. Sin `sort`, el orden por defecto es `relevance` cuando `q` contiene texto y `createdAt,desc` cuando no (`relevance` sin `q` también ordena por `createdAt,desc`). La relevancia prioriza ISBN exacto, título igual al texto, título que empieza por el texto, todas las palabras como palabra completa en el título, fragmento en el título, autores, serie y sinopsis, desempatando por fecha de primera publicación descendente e `id` ascendente; en tolerancia a errores ordena por similitud de título descendente con el mismo desempate salvo orden explícito. Cualquier otra clave o `relevance,asc` se rechaza con 400 (`sort debe ser relevance, title, price, publicationDate o createdAt, opcionalmente seguido de ,asc o ,desc (relevance solo admite ,desc)`). Paginado con `page` (desde 0, 0 por defecto) y `size` (entre 1 y 100, 20 por defecto); un `size` fuera de rango se rechaza con 400.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Página de productos"),
					@ApiResponse(responseCode = "400", description = "Parámetros inválidos",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public PageResponse<ProductSummaryResponse> list(@Valid @ModelAttribute ProductSearchRequest request) {
		CatalogPage<ProductCard> page = this.reads.searchProducts(request.toCriteria(), request.toPageable());
		Map<UUID, ProductRating> ratings = this.reads.ratingsOf(page.content().stream().map(ProductCard::id).toList());
		Map<UUID, StockStatus> stock = this.reads.stockOf(page.content().stream().map(ProductCard::id).toList());
		return PageResponse.from(page.map(card -> this.mapper.toSummary(card,
				ratings.getOrDefault(card.id(), ProductRating.empty()),
				stock.getOrDefault(card.id(), StockStatus.OUT_OF_STOCK), this.pricing)));
	}

	@GetMapping("/{id}")
	@SecurityRequirements
	@Operation(operationId = "getProduct", summary = "Detalle de un producto publicado",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve la ficha completa de un producto publicado: sinopsis, autores, editorial, géneros, ISBN, idioma, páginas, fecha de publicación, precio en CLP, portada, serie, número de volumen y valoración con su distribución por estrellas. Responde 404 si el producto no existe o no está publicado, y 400 si el identificador no es un UUID.",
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
		return this.mapper.toDetail(product, rating, this.reads.stockOf(id), this.pricing);
	}

	@GetMapping("/{id}/related")
	@SecurityRequirements
	@Operation(operationId = "listRelatedProducts", summary = "Hasta 12 productos relacionados",
			description = "Operación anónima: no requiere autenticación ni rol. Devuelve hasta 12 productos publicados relacionados, en este orden de prioridad y sin repetidos ni el propio producto: otros tomos de la misma serie (por número de volumen), otros títulos de los mismos autores y otros del mismo género (los dos últimos del más reciente al más antiguo). Cada elemento es un resumen como el de `listProducts`. Responde 404 si el producto no existe o no está publicado, y 400 si el identificador no es un UUID.",
			responses = {
					@ApiResponse(responseCode = "200", description = "Productos relacionados",
							content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
									array = @ArraySchema(schema = @Schema(implementation = ProductSummaryResponse.class)))),
					@ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))),
					@ApiResponse(responseCode = "404", description = "Producto no encontrado",
							content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
									schema = @Schema(implementation = ProblemDetail.class))) })
	public List<ProductSummaryResponse> related(@PathVariable UUID id) {
		List<ProductCard> cards = this.reads.related(id);
		List<UUID> ids = cards.stream().map(ProductCard::id).toList();
		Map<UUID, ProductRating> ratings = this.reads.ratingsOf(ids);
		Map<UUID, StockStatus> stock = this.reads.stockOf(ids);
		return cards.stream()
			.map(card -> this.mapper.toSummary(card, ratings.getOrDefault(card.id(), ProductRating.empty()),
					stock.getOrDefault(card.id(), StockStatus.OUT_OF_STOCK), this.pricing))
			.toList();
	}

}

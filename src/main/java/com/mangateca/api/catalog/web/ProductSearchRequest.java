package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.ProductRanking;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductType;

/**
 * Parámetros de búsqueda del listado de productos. El orden admite solo una lista blanca de claves.
 */
@ParameterObject
@ValidPriceRange
@ValidPublicationRange
public record ProductSearchRequest(
		@Min(value = 0, message = "page debe ser mayor o igual que 0")
		@Max(value = PageParams.MAX_PAGE, message = "page debe ser menor o igual que 500") Integer page,
		@Min(value = 1, message = "size debe ser mayor o igual que 1")
		@Max(value = PageParams.MAX_SIZE, message = "size debe ser menor o igual que 100") Integer size,
		@Parameter(description = "`relevance` (o `relevance,desc`), `title`, `price`, `publicationDate` o `createdAt` (fecha de primera publicación); las cuatro últimas admiten `,asc` o `,desc` (ascendente por defecto). `bestSelling` ordena por unidades vendidas en pedidos pagados de los últimos 30 días (puede retrasarse hasta 1 h) y `rating` por valoración media de mejor a peor (con menos de 3 reseñas visibles va después); ambas admiten `,desc` y desempatan por primera publicación descendente e `id`. Sin `sort`, el orden por defecto en catálogo público es `relevance` cuando `q` tiene texto y `createdAt,desc` en otro caso (`relevance` sin `q` equivale a `createdAt,desc`). Relevancia de mejor a peor: ISBN exacto; título igual al texto; título que empieza por el texto; todas las palabras como palabra completa en el título; todas las palabras parcialmente en el título; autores; serie; sinopsis (empates: primera publicación descendente y luego `id`). En tolerancia a errores (ver `q`), ordena por título más parecido con el mismo desempate.") @Pattern(regexp = "^((title|price|publicationDate|createdAt)(,(asc|desc))?|relevance(,desc)?|bestSelling(,desc)?|rating(,desc)?)$",
				message = "sort debe ser relevance, title, price, publicationDate o createdAt, opcionalmente seguido de ,asc o ,desc (relevance solo admite ,desc)") @Nullable String sort,
		@Parameter(description = "Texto literal de búsqueda, de hasta 100 caracteres; en blanco se ignora. Todas las palabras deben aparecer, sin distinguir mayúsculas ni tildes, en al menos uno de estos campos: título o nombre de la serie (coincidencia parcial), autor (coincidencia parcial) o sinopsis (solo palabra completa: `ana` no coincide con «mañana»). Alternativamente, el texto completo puede ser el ISBN del producto (con o sin guiones). Los caracteres especiales son siempre literales. Si ningún producto coincide en el catálogo público con los filtros aplicados, se devuelven los publicados cuyo título se parezca tolerando una letra cambiada, añadida u omitida en palabras de 4 o más letras, respetando los filtros y sin alterar la forma de la respuesta.") @Size(max = 100, message = "q debe tener como máximo 100 caracteres") @Nullable String q,
		@Parameter(description = FILTER_DESCRIPTION) @Size(max = MAX_FILTER_VALUES, message = "type admite como máximo 20 valores") @Nullable List<ProductType> type,
		@Parameter(description = FILTER_DESCRIPTION) @Size(max = MAX_FILTER_VALUES, message = "genreId admite como máximo 20 valores") @Nullable List<UUID> genreId,
		@Parameter(description = FILTER_DESCRIPTION) @Size(max = MAX_FILTER_VALUES, message = "authorId admite como máximo 20 valores") @Nullable List<UUID> authorId,
		@Parameter(description = FILTER_DESCRIPTION) @Size(max = MAX_FILTER_VALUES, message = "publisherId admite como máximo 20 valores") @Nullable List<UUID> publisherId,
		@Parameter(description = FILTER_DESCRIPTION) @Size(max = MAX_FILTER_VALUES, message = "seriesId admite como máximo 20 valores") @Nullable List<UUID> seriesId,
		@Positive(message = "minPrice debe ser mayor que 0") @Nullable Long minPrice,
		@Positive(message = "maxPrice debe ser mayor que 0") @Nullable Long maxPrice,
		@Parameter(description = "Fecha de publicación mínima, inclusiva (ISO `yyyy-MM-dd`); no puede ser posterior a `publishedTo`.") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate publishedFrom,
		@Parameter(description = "Fecha de publicación máxima, inclusiva (ISO `yyyy-MM-dd`).") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate publishedTo,
		@Parameter(description = "`true` deja solo productos con stock; `false` o ausente no filtra.") @Nullable Boolean available,
		@Parameter(description = "`true` deja solo productos con una oferta vigente; `false` o ausente no filtra. `minPrice`, `maxPrice` y `sort=price` usan el precio efectivo (el de la oferta vigente si la hay).") @Nullable Boolean onSale) implements RangeFilters {

	/** Máximo de valores por filtro de lista: acota el tamaño de la consulta. */
	public static final int MAX_FILTER_VALUES = 20;

	static final String FILTER_DESCRIPTION = "Admite varios valores, repetidos (`genreId=a&genreId=b`) o separados por comas (`genreId=a,b`); basta con cumplir uno de ellos (hasta 20). Un solo valor se comporta como siempre.";

	private static final Sort DEFAULT_PUBLIC_SORT = Sort.by(Sort.Direction.DESC, "createdAt", "id");

	private static final Map<String, String> SORT_PROPERTIES = Map.of("title", "title", "price", "price",
			"publicationDate", "publicationDate", "createdAt", "createdAt");

	public ProductSearchRequest(@Nullable Integer page, @Nullable Integer size, @Nullable String sort,
			@Nullable String q, @Nullable List<ProductType> type, @Nullable List<UUID> genreId,
			@Nullable List<UUID> authorId, @Nullable List<UUID> publisherId, @Nullable List<UUID> seriesId,
			@Nullable Long minPrice, @Nullable Long maxPrice,
			@Nullable LocalDate publishedFrom, @Nullable LocalDate publishedTo, @Nullable Boolean available,
			@Nullable Boolean onSale) {
		PageParams params = new PageParams(page, size);
		this.page = params.page();
		this.size = params.size();
		this.sort = sort == null || sort.isBlank() ? null : sort;
		this.q = q;
		this.type = type;
		this.genreId = genreId;
		this.authorId = authorId;
		this.publisherId = publisherId;
		this.seriesId = seriesId;
		this.minPrice = minPrice;
		this.maxPrice = maxPrice;
		this.publishedFrom = publishedFrom;
		this.publishedTo = publishedTo;
		this.available = available;
		this.onSale = onSale;
	}

	public ProductSearchCriteria toCriteria() {
		String text = q == null ? null : q.strip();
		return new ProductSearchCriteria(text == null || text.isEmpty() ? null : text, asSet(type), asSet(genreId),
				asSet(authorId), asSet(publisherId), asSet(seriesId), minPrice == null ? null : Money.clp(minPrice),
				maxPrice == null ? null : Money.clp(maxPrice), publishedFrom, publishedTo, available, ranking(), onSale,
				null);
	}

	private static <T> @Nullable Set<T> asSet(@Nullable List<T> values) {
		return values == null ? null : new LinkedHashSet<>(values);
	}

	private @Nullable ProductRanking ranking() {
		if (sort == null) {
			return null;
		}
		String key = sort.split(",")[0];
		return switch (key) {
			case "bestSelling" -> ProductRanking.BEST_SELLING;
			case "rating" -> ProductRanking.RATING;
			default -> null;
		};
	}

	public Pageable toPageable() {
		boolean hasText = q != null && !q.isBlank();
		if (sort == null || "relevance".equals(sort) || "relevance,desc".equals(sort)) {
			return hasText ? PageRequest.of(page, size) : PageRequest.of(page, size, DEFAULT_PUBLIC_SORT);
		}
		if (ranking() != null) {
			return PageRequest.of(page, size);
		}
		String[] parts = sort.split(",");
		String property = SORT_PROPERTIES.get(parts[0]);
		if (property == null) {
			throw new IllegalStateException("Clave de orden no permitida");
		}
		Sort.Direction direction = parts.length > 1 ? Sort.Direction.fromString(parts[1]) : Sort.Direction.ASC;
		return PageRequest.of(page, size, Sort.by(direction, property, "id"));
	}

}

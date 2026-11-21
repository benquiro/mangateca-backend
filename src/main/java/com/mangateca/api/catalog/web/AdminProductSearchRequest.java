package com.mangateca.api.catalog.web;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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
 * Parámetros de búsqueda del listado administrativo de productos: admite además {@code sort=stock} y {@code sort=status}
 * (punto 7).
 */
@ParameterObject
@ValidPriceRange
@ValidPublicationRange
public record AdminProductSearchRequest(
		@Min(value = 0, message = "page debe ser mayor o igual que 0")
		@Max(value = PageParams.MAX_PAGE, message = "page debe ser menor o igual que 500") Integer page,
		@Min(value = 1, message = "size debe ser mayor o igual que 1")
		@Max(value = PageParams.MAX_SIZE, message = "size debe ser menor o igual que 100") Integer size,
		@Parameter(description = "`relevance` (o `relevance,desc`), `title`, `price`, `publicationDate`, `createdAt`, `stock` o `status` (con `,asc` o `,desc`; ascendente por defecto), o `bestSelling` / `rating` (con `,desc` opcional). Sin `sort`, conserva `createdAt,desc`.")
		@Pattern(regexp = "^((title|price|publicationDate|createdAt|stock|status)(,(asc|desc))?|relevance(,desc)?|bestSelling(,desc)?|rating(,desc)?)$",
				message = "sort debe ser relevance, title, price, publicationDate, createdAt, stock o status, opcionalmente seguido de ,asc o ,desc")
		@Nullable String sort,
		@Size(max = 100, message = "q debe tener como máximo 100 caracteres") @Nullable String q,
		@Nullable ProductType type, @Nullable UUID genreId, @Nullable UUID authorId, @Nullable UUID publisherId,
		@Nullable UUID seriesId, @Positive(message = "minPrice debe ser mayor que 0") @Nullable Long minPrice,
		@Positive(message = "maxPrice debe ser mayor que 0") @Nullable Long maxPrice,
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate publishedFrom,
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate publishedTo,
		@Nullable Boolean available, @Nullable Boolean onSale) implements RangeFilters {

	private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "createdAt", "id");

	private static final Map<String, String> SORT_PROPERTIES = Map.of("title", "title", "price", "price",
			"publicationDate", "publicationDate", "createdAt", "createdAt", "stock", "stock", "status", "status");

	public AdminProductSearchRequest(@Nullable Integer page, @Nullable Integer size, @Nullable String sort,
			@Nullable String q, @Nullable ProductType type, @Nullable UUID genreId, @Nullable UUID authorId,
			@Nullable UUID publisherId, @Nullable UUID seriesId, @Nullable Long minPrice, @Nullable Long maxPrice,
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
		return new ProductSearchCriteria(text == null || text.isEmpty() ? null : text, ProductSearchCriteria.one(type),
				ProductSearchCriteria.one(genreId), ProductSearchCriteria.one(authorId),
				ProductSearchCriteria.one(publisherId), ProductSearchCriteria.one(seriesId),
				minPrice == null ? null : Money.clp(minPrice),
				maxPrice == null ? null : Money.clp(maxPrice), publishedFrom, publishedTo, available, ranking(), onSale,
				null);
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
			return hasText ? PageRequest.of(page, size) : PageRequest.of(page, size, DEFAULT_SORT);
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

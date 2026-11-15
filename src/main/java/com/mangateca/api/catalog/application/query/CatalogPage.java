package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.function.Function;

/**
 * Página inmutable de vistas del catálogo: lo que la caché guarda en lugar de una {@code Page} de Spring Data.
 *
 * @param page número de página (desde 0)
 * @param size tamaño de página pedido
 */
public record CatalogPage<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

	public CatalogPage {
		content = List.copyOf(content);
	}

	public <R> CatalogPage<R> map(Function<? super T, ? extends R> converter) {
		return new CatalogPage<>(this.content.stream().<R>map(converter).toList(), this.page, this.size,
				this.totalElements, this.totalPages);
	}

}

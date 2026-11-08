package com.mangateca.api.inventory.web;

import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Respuesta paginada de los listados del inventario. Copia deliberada de la de {@code catalog} (interna): moverla a
 * {@code platform} cuando un tercer módulo pagine (research R12 de la 005).
 */
public record PageResponse<T>(List<T> content, PageMetadata page) {

	public PageResponse {
		content = List.copyOf(content);
	}

	public static <T> PageResponse<T> from(Page<T> page) {
		return new PageResponse<>(page.getContent(), new PageMetadata(page.getSize(), page.getNumber(),
				page.getTotalElements(), page.getTotalPages()));
	}

	public record PageMetadata(int size, int number, long totalElements, int totalPages) {
	}

}

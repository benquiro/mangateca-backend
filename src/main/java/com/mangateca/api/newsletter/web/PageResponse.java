package com.mangateca.api.newsletter.web;

import java.util.List;
import org.springframework.data.domain.Page;

/** Respuesta paginada del listado de administración del boletín. Copia deliberada de la de {@code order} (research R9). */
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

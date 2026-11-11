package com.mangateca.api.order.web;

import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Respuesta paginada de los listados de órdenes. Copia deliberada de la de {@code inventory} (interna):
 * {@code order} es el tercer módulo que pagina, candidato a moverla a {@code platform} en una feature propia.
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

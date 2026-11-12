package com.mangateca.api.audit.web;

import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Respuesta paginada de la consulta de auditoría. Copia deliberada de la de {@code order.web}
 * (interna): mismo formato que los listados de 004-008.
 */
public record PageResponse<T>(List<T> content, PageMetadata page) {

  public PageResponse {
    content = List.copyOf(content);
  }

  public static <T> PageResponse<T> from(Page<T> page) {
    return new PageResponse<>(
        page.getContent(),
        new PageMetadata(
            page.getSize(), page.getNumber(), page.getTotalElements(), page.getTotalPages()));
  }

  public record PageMetadata(int size, int number, long totalElements, int totalPages) {}
}

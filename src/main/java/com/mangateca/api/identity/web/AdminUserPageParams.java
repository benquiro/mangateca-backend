package com.mangateca.api.identity.web;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * Paginacion del listado de cuentas. A diferencia de {@link PageParams}, un {@code size} mayor que
 * el maximo se recorta a 100 en lugar de rechazarse (US1-5, research R8); {@code size} menor que 1
 * y {@code page} fuera de rango siguen respondiendo 400.
 */
@ParameterObject
public record AdminUserPageParams(
    @Parameter(description = "Pagina desde 0. Fuera de 0..1000000 => 400 en `page`.")
        @Min(value = 0, message = "page debe ser mayor o igual que 0")
        @Max(value = PageParams.MAX_PAGE, message = "page debe ser menor o igual que 1000000")
        Integer page,
    @Parameter(description = "Tamano de pagina (por defecto 20). Mayor que 100 se recorta a 100.")
        @Min(value = 1, message = "size debe ser mayor o igual que 1")
        Integer size) {

  private static final int DEFAULT_SIZE = 20;

  public AdminUserPageParams(@Nullable Integer page, @Nullable Integer size) {
    this.page = page == null ? 0 : page;
    this.size = size == null ? DEFAULT_SIZE : Math.min(size, PageParams.MAX_SIZE);
  }

  /** Mas reciente primero; {@code id} desempata para que la paginacion sea estable. */
  public PageRequest toPageRequest() {
    return PageRequest.of(
        page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
  }
}

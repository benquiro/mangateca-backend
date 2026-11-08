package com.mangateca.api.inventory.web;

import com.mangateca.api.catalog.ProductStatus;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;

/** Filtros combinables del listado de stocks. Un {@code status} desconocido o un {@code lowStock} no booleano → 400. */
@ParameterObject
public record StockLevelFilter(@Nullable Boolean lowStock, @Nullable ProductStatus status) {

}

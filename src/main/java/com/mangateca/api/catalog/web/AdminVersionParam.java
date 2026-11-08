package com.mangateca.api.catalog.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** Parámetro de consulta {@code version} para operaciones con control de versión sin cuerpo. */
public record AdminVersionParam(@NotNull @PositiveOrZero Long version) {

}

package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.PublicationStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** Cuerpo del cambio de estado de publicación de un producto. */
public record AdminProductStatusRequest(@NotNull PublicationStatus status, @NotNull @PositiveOrZero Long version) {

}

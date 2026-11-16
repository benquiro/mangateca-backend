package com.mangateca.api.catalog.web;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.CollectionStatus;

import jakarta.validation.constraints.NotNull;

/** Cuerpo del cambio de estado de una colección: {@code PUBLISHED} la publica, {@code DRAFT} la retira. */
public record AdminCollectionStatusRequest(@NotNull(message = "El estado es obligatorio") @Nullable CollectionStatus status) {

}

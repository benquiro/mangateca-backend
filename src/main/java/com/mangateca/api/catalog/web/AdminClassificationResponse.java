package com.mangateca.api.catalog.web;

import java.util.UUID;

/** Elemento con nombre y recuento total de productos asociados en administración (punto 14). */
public record AdminClassificationResponse(UUID id, String name, long productCount) {
}

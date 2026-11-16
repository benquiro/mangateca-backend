package com.mangateca.api.catalog.web;

import java.util.UUID;

/** Una opción de recuento: la clasificación y cuántos productos publicados la tienen. */
public record FacetCountResponse(UUID id, String name, long count) {
}

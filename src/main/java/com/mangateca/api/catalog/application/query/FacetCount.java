package com.mangateca.api.catalog.application.query;

import java.util.UUID;

/** Una opción de un grupo de recuentos: la clasificación y cuántos productos publicados la tienen. */
public record FacetCount(UUID id, String name, long count) {

}

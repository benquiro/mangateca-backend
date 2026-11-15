package com.mangateca.api.catalog.application.query;

import java.util.UUID;

/** Vista inmutable de una clasificación (autor, editorial, género o serie referida) para la caché. */
public record NamedView(UUID id, String name) {

}

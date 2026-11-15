package com.mangateca.api.catalog.application.query;

import java.util.UUID;

/** Vista inmutable de una serie, con los campos de {@code SeriesResponse}. */
public record SeriesView(UUID id, String name, String description) {

}

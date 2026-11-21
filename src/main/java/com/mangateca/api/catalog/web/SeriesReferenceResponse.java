package com.mangateca.api.catalog.web;

import java.util.UUID;

/** Serie de un producto con el total de sus tomos publicados. */
public record SeriesReferenceResponse(UUID id, String name, long volumeCount) {
}

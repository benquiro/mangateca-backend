package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.UUID;

/** Proyección de solo lectura de un producto, sin relaciones; interna de {@code catalog}. */
public record ProductHeader(UUID id, String title, PublicationStatus status, Instant createdAt, String coverUrl) {

}

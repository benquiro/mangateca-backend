package com.mangateca.api.catalog;

import java.time.Instant;
import java.util.UUID;

/**
 * API pública del módulo {@code catalog}, consumida por {@code inventory}: datos mínimos de un producto, sin exponer
 * la entidad.
 */
public record ProductSnapshot(UUID id, String title, ProductStatus status, Instant createdAt, String coverUrl) {

}

package com.mangateca.api.catalog.application.query;

import com.mangateca.api.catalog.domain.AuthorRole;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Autor de un producto con su papel ({@code null} si no está definido), para la ficha y su caché. */
public record AuthorCreditView(UUID id, String name, @Nullable AuthorRole role) {
}

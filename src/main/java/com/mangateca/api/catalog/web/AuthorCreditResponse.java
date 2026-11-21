package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.AuthorRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Autor de un producto con su papel en él. */
public record AuthorCreditResponse(UUID id, String name,
		@Schema(nullable = true, description = "Papel del autor en este producto: `STORY` (guion), `ART` (dibujo) o `STORY_AND_ART`; nulo si no está definido.") @Nullable AuthorRole role) {
}

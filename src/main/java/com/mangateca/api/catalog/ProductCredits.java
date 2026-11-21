package com.mangateca.api.catalog;

import java.util.List;
import java.util.UUID;

/**
 * API pública del módulo {@code catalog}, consumida por {@code cart}: autores y editorial de un producto, sin exponer la
 * entidad.
 */
public record ProductCredits(List<Credit> authors, Credit publisher) {

	public ProductCredits {
		authors = List.copyOf(authors);
	}

	/** Autor o editorial referido por su identificador y nombre. */
	public record Credit(UUID id, String name) {
	}

}

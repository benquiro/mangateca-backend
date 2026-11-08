package com.mangateca.api.inventory.application;

import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Extrae el nombre de la restricción violada sin leer mensajes (contienen valores del usuario). Copia del helper
 * interno de {@code catalog}, que no es API pública.
 */
final class ConstraintNames {

	static final String STOCK_LEVELS_PRODUCT_FK = "stock_levels_product_id_fkey";

	static final String STOCK_MOVEMENTS_PRODUCT_FK = "stock_movements_product_id_fkey";

	static final String STOCK_MOVEMENTS_PRODUCT_VERSION_UK = "stock_movements_product_version_uk";

	private ConstraintNames() {
	}

	static Optional<String> of(DataIntegrityViolationException exception) {
		for (Throwable t = exception; t != null; t = t.getCause()) {
			if (t instanceof ConstraintViolationException cve && cve.getConstraintName() != null) {
				return Optional.of(cve.getConstraintName());
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return Optional.empty();
	}

}

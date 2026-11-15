package com.mangateca.api.catalog.application.admin;

import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** Extrae el nombre de la restricción violada sin leer mensajes (contienen valores del usuario). */
final class ConstraintNames {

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

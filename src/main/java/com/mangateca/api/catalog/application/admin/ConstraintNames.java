package com.mangateca.api.catalog.application.admin;

import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** Extrae el nombre de la restricción violada sin leer mensajes (contienen valores del usuario). */
final class ConstraintNames {

	/** Restricción de exclusión de {@code product_offers}: ofertas del mismo producto que se solapan (SQLSTATE 23P01). */
	static final String OFFER_NO_OVERLAP = "product_offers_no_overlap";

	private ConstraintNames() {
	}

	/** SQLSTATE de una violación de restricción de exclusión (PostgreSQL), que Hibernate no nombra. */
	static final String EXCLUSION_VIOLATION = "23P01";

	/** Alguna causa lleva el SQLSTATE dado; no lee mensajes. */
	static boolean hasSqlState(Throwable exception, String sqlState) {
		for (Throwable t = exception; t != null; t = t.getCause()) {
			if (t instanceof java.sql.SQLException sql && sqlState.equals(sql.getSQLState())) {
				return true;
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return false;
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

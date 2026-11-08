package com.mangateca.api.inventory.application;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Producto inexistente para el inventario. El cuerpo es copia exacta del 404 de {@code catalog}, de modo que las
 * respuestas sean indistinguibles. No lleva datos del recurso.
 */
public class InventoryNotFoundException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	public InventoryNotFoundException() {
		super(HttpStatus.NOT_FOUND, notFoundProblem(), null);
	}

	private static ProblemDetail notFoundProblem() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Recurso no encontrado.");
		problem.setType(URI.create("about:blank"));
		problem.setTitle(HttpStatus.NOT_FOUND.getReasonPhrase());
		return problem;
	}

}

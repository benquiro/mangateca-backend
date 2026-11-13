package com.mangateca.api.wishlist.application;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El producto no existe o no está publicado (404, sin revelar cuál de los dos). */
public class WishlistProductNotFoundException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "Recurso no encontrado.";

	public WishlistProductNotFoundException() {
		super(HttpStatus.NOT_FOUND, ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, DETAIL), null);
	}

}

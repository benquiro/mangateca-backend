package com.mangateca.api.review.domain;

/** La reseña no admite la operación en su estado actual. Sin estado HTTP: la aplicación la traduce (research R9). */
public class ReviewTransitionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ReviewTransitionException() {
		super("La reseña no admite esta operación en su estado actual.");
	}

}

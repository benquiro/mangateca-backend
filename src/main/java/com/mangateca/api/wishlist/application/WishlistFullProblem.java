package com.mangateca.api.wishlist.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La lista de deseos ya tiene el máximo de productos (409). */
public class WishlistFullProblem extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "Tu lista de deseos está llena (máximo 100 productos).";

	public WishlistFullProblem() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(URI.create("urn:mangateca:problem:wishlist-full"));
		problem.setTitle("Conflict");
		return problem;
	}

}

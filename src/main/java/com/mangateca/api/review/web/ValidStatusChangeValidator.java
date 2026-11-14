package com.mangateca.api.review.web;

import com.mangateca.api.review.domain.Review;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Valida el motivo según el estado solicitado y registra la violación en el nodo {@code reason}. */
public class ValidStatusChangeValidator implements ConstraintValidator<ValidStatusChange, ReviewStatusRequest> {

	@Override
	public boolean isValid(@Nullable ReviewStatusRequest value, ConstraintValidatorContext context) {
		if (value == null || value.status() == null) {
			return true;
		}
		String message = switch (value.status()) {
			case HIDDEN -> hiddenViolation(value.reason());
			case VISIBLE -> value.reason() == null ? null : "el motivo solo se admite al ocultar la reseña";
		};
		if (message == null) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(message).addPropertyNode("reason").addConstraintViolation();
		return false;
	}

	private static @Nullable String hiddenViolation(@Nullable String reason) {
		if (reason == null) {
			return "el motivo es obligatorio al ocultar la reseña";
		}
		if (reason.length() > Review.MAX_REASON_LENGTH) {
			return "el motivo debe tener entre 1 y 500 caracteres";
		}
		return null;
	}

}

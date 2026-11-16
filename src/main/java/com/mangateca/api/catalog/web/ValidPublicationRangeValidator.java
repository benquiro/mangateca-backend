package com.mangateca.api.catalog.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Valida el rango de publicación y registra la violación en el nodo {@code publishedFrom}. */
public class ValidPublicationRangeValidator implements ConstraintValidator<ValidPublicationRange, ProductSearchRequest> {

	@Override
	public boolean isValid(@Nullable ProductSearchRequest value, ConstraintValidatorContext context) {
		if (value == null || value.publishedFrom() == null || value.publishedTo() == null
				|| !value.publishedFrom().isAfter(value.publishedTo())) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
			.addPropertyNode("publishedFrom")
			.addConstraintViolation();
		return false;
	}

}

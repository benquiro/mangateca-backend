package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.Isbn;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Valida el ISBN con {@link Isbn#parse(String)}; {@code null} se considera válido. */
public class ValidIsbnValidator implements ConstraintValidator<ValidIsbn, String> {

	@Override
	public boolean isValid(@Nullable String value, ConstraintValidatorContext context) {
		return value == null || Isbn.parse(value).isPresent();
	}

}

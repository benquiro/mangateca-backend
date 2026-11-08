package com.mangateca.api.catalog.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Valida la longitud del texto una vez recortado; los nulos los cubre {@code @NotBlank}. */
public class MaxStrippedLengthValidator implements ConstraintValidator<MaxStrippedLength, String> {

	private int max;

	@Override
	public void initialize(MaxStrippedLength constraint) {
		this.max = constraint.value();
	}

	@Override
	public boolean isValid(@Nullable String value, ConstraintValidatorContext context) {
		return value == null || value.strip().length() <= this.max;
	}

}

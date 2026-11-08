package com.mangateca.api.catalog.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Registra la violación en el campo que falta cuando solo uno de serie/volumen está presente. */
public class ValidSeriesVolumeValidator implements ConstraintValidator<ValidSeriesVolume, AdminProductRequest> {

	@Override
	public boolean isValid(@Nullable AdminProductRequest value, ConstraintValidatorContext context) {
		if (value == null || (value.seriesId() == null) == (value.volumeNumber() == null)) {
			return true;
		}
		String missing = value.seriesId() == null ? "seriesId" : "volumeNumber";
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
			.addPropertyNode(missing)
			.addConstraintViolation();
		return false;
	}

}

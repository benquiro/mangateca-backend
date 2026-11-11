package com.mangateca.api.order.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Validador de {@link ValidPeriod}. */
public class ValidPeriodValidator implements ConstraintValidator<ValidPeriod, AdminOrderSearchParams> {

	@Override
	public boolean isValid(AdminOrderSearchParams params, ConstraintValidatorContext context) {
		if (params == null || params.from() == null || params.to() == null || !params.from().isAfter(params.to())) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
			.addPropertyNode("from")
			.addConstraintViolation();
		return false;
	}

}

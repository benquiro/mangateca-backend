package com.mangateca.api.catalog.web;

import org.jspecify.annotations.Nullable;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Valida precios y periodo de la oferta; cada violación se registra en el campo que la causa. */
public class ValidOfferRequestValidator implements ConstraintValidator<ValidOfferRequest, AdminProductOfferRequest> {

	@Override
	public boolean isValid(@Nullable AdminProductOfferRequest value, ConstraintValidatorContext context) {
		if (value == null) {
			return true;
		}
		boolean valid = true;
		context.disableDefaultConstraintViolation();
		if (value.salePrice() != null && value.previousPrice() != null && value.previousPrice() <= value.salePrice()) {
			context.buildConstraintViolationWithTemplate("previousPrice debe ser mayor que salePrice")
				.addPropertyNode("previousPrice")
				.addConstraintViolation();
			valid = false;
		}
		if (value.startsAt() != null && value.endsAt() != null && !value.endsAt().isAfter(value.startsAt())) {
			context.buildConstraintViolationWithTemplate("endsAt debe ser posterior a startsAt")
				.addPropertyNode("endsAt")
				.addConstraintViolation();
			valid = false;
		}
		return valid;
	}

}

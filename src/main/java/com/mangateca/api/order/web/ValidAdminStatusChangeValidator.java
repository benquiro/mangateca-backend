package com.mangateca.api.order.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Validador de {@link ValidAdminStatusChange}. Los mensajes no incluyen valores enviados. */
public class ValidAdminStatusChangeValidator
		implements ConstraintValidator<ValidAdminStatusChange, AdminOrderStatusRequest> {

	@Override
	public boolean isValid(AdminOrderStatusRequest request, ConstraintValidatorContext context) {
		if (request == null || !AdminOrderStatusRequest.CANCELLED.equals(request.status())) {
			return true;
		}
		boolean valid = true;
		context.disableDefaultConstraintViolation();
		if (request.note() == null) {
			context.buildConstraintViolationWithTemplate("la nota es obligatoria para cancelar")
				.addPropertyNode("note")
				.addConstraintViolation();
			valid = false;
		}
		if (request.expectedStatus() == null) {
			context.buildConstraintViolationWithTemplate("el estado esperado es obligatorio para cancelar")
				.addPropertyNode("expectedStatus")
				.addConstraintViolation();
			valid = false;
		}
		return valid;
	}

}

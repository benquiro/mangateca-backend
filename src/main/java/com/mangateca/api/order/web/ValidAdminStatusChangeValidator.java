package com.mangateca.api.order.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Validador de {@link ValidAdminStatusChange}. Los mensajes no incluyen valores enviados. */
public class ValidAdminStatusChangeValidator
		implements ConstraintValidator<ValidAdminStatusChange, AdminOrderStatusRequest> {

	@Override
	public boolean isValid(AdminOrderStatusRequest request, ConstraintValidatorContext context) {
		if (request == null || request.status() == null) {
			return true;
		}
		return switch (request.status()) {
			case AdminOrderStatusRequest.SHIPPED -> validateShipped(request, context);
			case AdminOrderStatusRequest.DELIVERED -> validateNoShipment(request, context);
			case AdminOrderStatusRequest.CANCELLED -> validateCancelled(request, context);
			default -> true;
		};
	}

	private static boolean validateShipped(AdminOrderStatusRequest request, ConstraintValidatorContext context) {
		boolean valid = true;
		context.disableDefaultConstraintViolation();
		if (request.carrier() == null) {
			addViolation(context, "el transportista es obligatorio para despachar", "carrier");
			valid = false;
		}
		if (request.trackingNumber() == null) {
			addViolation(context, "el número de guía es obligatorio para despachar", "trackingNumber");
			valid = false;
		}
		return valid;
	}

	private static boolean validateNoShipment(AdminOrderStatusRequest request, ConstraintValidatorContext context) {
		boolean valid = true;
		context.disableDefaultConstraintViolation();
		if (request.carrier() != null) {
			addViolation(context, "el transportista solo se admite al despachar (SHIPPED)", "carrier");
			valid = false;
		}
		if (request.trackingNumber() != null) {
			addViolation(context, "el número de guía solo se admite al despachar (SHIPPED)", "trackingNumber");
			valid = false;
		}
		return valid;
	}

	private static boolean validateCancelled(AdminOrderStatusRequest request, ConstraintValidatorContext context) {
		boolean valid = validateNoShipment(request, context);
		if (request.note() == null) {
			addViolation(context, "la nota es obligatoria para cancelar", "note");
			valid = false;
		}
		if (request.expectedStatus() == null) {
			addViolation(context, "el estado esperado es obligatorio para cancelar", "expectedStatus");
			valid = false;
		}
		return valid;
	}

	private static void addViolation(ConstraintValidatorContext context, String message, String field) {
		context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation();
	}

}

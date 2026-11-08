package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockMovement;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * Valida {@code delta} frente al motivo (nodo {@code delta}) y la longitud de la nota recortada (nodo {@code note}).
 * Los campos nulos y el motivo desconocido los rechazan {@code @NotNull} y {@code @Pattern}. Los mensajes no
 * incluyen los valores enviados.
 */
public class ValidStockAdjustmentValidator implements ConstraintValidator<ValidStockAdjustment, StockAdjustmentRequest> {

	@Override
	public boolean isValid(@Nullable StockAdjustmentRequest value, ConstraintValidatorContext context) {
		if (value == null) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		boolean valid = true;
		String deltaError = deltaError(value.delta(), value.reason());
		if (deltaError != null) {
			addViolation(context, "delta", deltaError);
			valid = false;
		}
		String note = value.note();
		if (note != null && note.strip().length() > StockMovement.MAX_NOTE_LENGTH) {
			addViolation(context, "note", "note debe tener como máximo 500 caracteres");
			valid = false;
		}
		return valid;
	}

	private static @Nullable String deltaError(@Nullable Integer delta, @Nullable String reason) {
		if (delta == null) {
			return null;
		}
		if (delta == 0) {
			return "delta debe ser distinto de 0";
		}
		if (Math.abs((long) delta) > StockLevel.MAX_ADJUSTMENT) {
			return "delta debe estar entre -100000 y 100000";
		}
		AdjustmentReason parsed = parse(reason);
		if (parsed != null && !parsed.accepts(delta)) {
			return "el signo de delta no es compatible con el motivo";
		}
		return null;
	}

	private static @Nullable AdjustmentReason parse(@Nullable String reason) {
		if (reason == null) {
			return null;
		}
		return Arrays.stream(AdjustmentReason.values()).filter(r -> r.name().equals(reason)).findFirst().orElse(null);
	}

	private static void addViolation(ConstraintValidatorContext context, String field, String message) {
		context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation();
	}

}

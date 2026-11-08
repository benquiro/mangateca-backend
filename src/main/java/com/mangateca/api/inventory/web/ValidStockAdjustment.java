package com.mangateca.api.inventory.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Ajuste coherente: {@code delta} distinto de 0, dentro de ±100 000 y con el signo que admite el motivo; nota de
 * hasta 500 caracteres tras recortar (research R16).
 */
@Documented
@Constraint(validatedBy = ValidStockAdjustmentValidator.class)
@Target({ ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidStockAdjustment {

	String message() default "ajuste de stock no válido";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

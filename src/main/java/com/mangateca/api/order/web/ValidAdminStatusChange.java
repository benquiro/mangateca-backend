package com.mangateca.api.order.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Con {@code status = CANCELLED}, {@code note} y {@code expectedStatus} son obligatorios; cada ausencia se asigna a su
 * campo ({@code errors[].field}, research R7).
 */
@Documented
@Constraint(validatedBy = ValidAdminStatusChangeValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidAdminStatusChange {

	String message() default "cambio de estado inválido";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

package com.mangateca.api.order.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** {@code from} no puede ser posterior a {@code to}; el error se asigna al campo {@code from} (FR-008). */
@Documented
@Constraint(validatedBy = ValidPeriodValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidPeriod {

	String message() default "\"desde\" posterior a \"hasta\"";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

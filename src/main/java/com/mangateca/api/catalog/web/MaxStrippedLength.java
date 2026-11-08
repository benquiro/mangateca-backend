package com.mangateca.api.catalog.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Longitud máxima medida tras {@link String#strip()}, igual que el dominio. */
@Documented
@Constraint(validatedBy = MaxStrippedLengthValidator.class)
@Target({ElementType.RECORD_COMPONENT, ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface MaxStrippedLength {

	int value();

	String message() default "La longitud máxima es {value} caracteres";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

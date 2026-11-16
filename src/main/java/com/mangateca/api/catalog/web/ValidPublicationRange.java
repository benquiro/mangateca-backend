package com.mangateca.api.catalog.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Rango de publicación coherente: {@code publishedFrom} no puede ser posterior a {@code publishedTo}. */
@Documented
@Constraint(validatedBy = ValidPublicationRangeValidator.class)
@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidPublicationRange {

	String message() default "publishedFrom no puede ser posterior a publishedTo";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

package com.mangateca.api.catalog.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/** Coherencia de la oferta: {@code previousPrice > salePrice} y {@code endsAt > startsAt}, un error por campo. */
@Documented
@Constraint(validatedBy = ValidOfferRequestValidator.class)
@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidOfferRequest {

	String message() default "La oferta no es coherente";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

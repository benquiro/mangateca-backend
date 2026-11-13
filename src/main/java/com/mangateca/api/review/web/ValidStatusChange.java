package com.mangateca.api.review.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Coherencia entre estado y motivo: {@code HIDDEN} exige motivo de 1..500 caracteres; {@code VISIBLE} lo prohíbe. */
@Documented
@Constraint(validatedBy = ValidStatusChangeValidator.class)
@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidStatusChange {

	String message() default "el motivo no es coherente con el estado solicitado";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

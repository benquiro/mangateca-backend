package com.mangateca.api.catalog.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** ISBN-10 o ISBN-13 con dígito verificador válido (se admiten guiones y espacios). {@code null} es válido. */
@Documented
@Constraint(validatedBy = ValidIsbnValidator.class)
@Target({ ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER })
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidIsbn {

	String message() default "ISBN inválido";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

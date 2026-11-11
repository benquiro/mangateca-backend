package com.mangateca.api.identity.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Telefono conforme a {@code PhoneNumber}. {@code null} y en blanco son validos: la obligatoriedad
 * la decide {@code @NotBlank}.
 */
@Documented
@Constraint(validatedBy = ValidPhoneValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidPhone {

  String message() default "debe tener formato internacional: + seguido de 8 a 15 dígitos";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}

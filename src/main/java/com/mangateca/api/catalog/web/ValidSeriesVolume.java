package com.mangateca.api.catalog.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Serie y volumen deben informarse juntos o ninguno. */
@Documented
@Constraint(validatedBy = ValidSeriesVolumeValidator.class)
@Target({ ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidSeriesVolume {

	String message() default "seriesId y volumeNumber deben informarse juntos";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}

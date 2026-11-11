package com.mangateca.api.identity.web;

import com.mangateca.api.identity.domain.PhoneNumber;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Delega en {@link PhoneNumber#isValid}. */
public class ValidPhoneValidator implements ConstraintValidator<ValidPhone, String> {

  @Override
  public boolean isValid(@Nullable String value, ConstraintValidatorContext context) {
    return PhoneNumber.isValid(value);
  }
}

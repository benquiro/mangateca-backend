package com.mangateca.api.identity.domain;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Datos de una direccion de envio chilena. El constructor recorta los textos y valida (FR-007): un
 * {@code AddressDetails} invalido no puede existir. {@code complement} y {@code postalCode} vacios
 * quedan {@code null}.
 */
public record AddressDetails(
    String recipient,
    PhoneNumber phone,
    String street,
    @Nullable String complement,
    String commune,
    ChileanRegion region,
    @Nullable String postalCode) {

  public static final int MAX_RECIPIENT = 100;
  public static final int MAX_STREET = 150;
  public static final int MAX_COMPLEMENT = 100;
  public static final int MAX_COMMUNE = 100;

  private static final Pattern POSTAL_CODE = Pattern.compile("^[0-9]{7}$");

  public AddressDetails {
    recipient = required(recipient, MAX_RECIPIENT, "Recipient");
    street = required(street, MAX_STREET, "Street");
    commune = required(commune, MAX_COMMUNE, "Commune");
    complement = optional(complement);
    postalCode = optional(postalCode);
    if (complement != null && complement.length() > MAX_COMPLEMENT) {
      throw new IllegalArgumentException("Complement must be at most 100 characters");
    }
    if (postalCode != null && !POSTAL_CODE.matcher(postalCode).matches()) {
      throw new IllegalArgumentException("Postal code must be 7 digits");
    }
    if (phone == null || region == null) {
      throw new IllegalArgumentException("Phone and region must not be null");
    }
  }

  private static String required(@Nullable String value, int max, String name) {
    String stripped = value == null ? "" : value.strip();
    if (stripped.isEmpty() || stripped.length() > max) {
      throw new IllegalArgumentException(name + " must be 1 to " + max + " characters");
    }
    return stripped;
  }

  private static @Nullable String optional(@Nullable String value) {
    if (value == null) {
      return null;
    }
    String stripped = value.strip();
    return stripped.isEmpty() ? null : stripped;
  }

  /** No expone los datos: son personales y no deben llegar a los logs. */
  @Override
  public String toString() {
    return "AddressDetails[***]";
  }
}

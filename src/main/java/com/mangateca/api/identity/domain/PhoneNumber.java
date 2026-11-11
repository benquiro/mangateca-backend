package com.mangateca.api.identity.domain;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Telefono normalizado en formato internacional: {@code +} seguido de 8 a 15 digitos. */
public record PhoneNumber(String value) {

  private static final Pattern FORMAT = Pattern.compile("^\\+[0-9]{8,15}$");
  private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-.()]");

  public PhoneNumber {
    if (value == null || !FORMAT.matcher(value).matches()) {
      throw new IllegalArgumentException("Phone must be '+' followed by 8 to 15 digits");
    }
  }

  /** Recorta y elimina espacios, guiones, puntos y parentesis antes de validar. */
  public static PhoneNumber parse(String raw) {
    if (raw == null) {
      throw new IllegalArgumentException("Phone must not be null");
    }
    return new PhoneNumber(SEPARATORS.matcher(raw.strip()).replaceAll(""));
  }

  /** {@code null} o en blanco son validos: la obligatoriedad la decide quien usa el valor. */
  public static boolean isValid(@Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return true;
    }
    try {
      parse(raw);
      return true;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /** No expone el numero: es dato personal y no debe llegar a los logs. */
  @Override
  public String toString() {
    return "PhoneNumber[***]";
  }
}

package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumberTests {

  @Test
  @DisplayName("FR-003 / R4: parse recorta y elimina espacios, guiones, puntos y parentesis")
  void shouldNormalizeSeparators() {
    assertThat(PhoneNumber.parse(" +56 9 1234-5678 ").value()).isEqualTo("+56912345678");
    assertThat(PhoneNumber.parse("+56 (9) 1234.5678").value()).isEqualTo("+56912345678");
  }

  @ParameterizedTest
  @ValueSource(strings = {"+12345678", "+123456789012345"})
  @DisplayName("FR-003: 8 y 15 digitos tras el '+' son validos")
  void shouldAcceptBoundaryLengths(String raw) {
    assertThat(PhoneNumber.parse(raw).value()).isEqualTo(raw);
  }

  @ParameterizedTest
  @ValueSource(strings = {"+1234567", "+1234567890123456", "56912345678", "+56abc12345", "", "   "})
  @DisplayName("FR-003: 7 o 16 digitos, sin '+', con letras o vacio son invalidos")
  void shouldRejectInvalidNumbers(String raw) {
    assertThatThrownBy(() -> PhoneNumber.parse(raw)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("R4: isValid acepta null y en blanco (la obligatoriedad la decide @NotBlank)")
  void shouldTreatBlankAsValid() {
    assertThat(PhoneNumber.isValid(null)).isTrue();
    assertThat(PhoneNumber.isValid("")).isTrue();
    assertThat(PhoneNumber.isValid("   ")).isTrue();
    assertThat(PhoneNumber.isValid("+56 9 1234 5678")).isTrue();
    assertThat(PhoneNumber.isValid("abc")).isFalse();
  }
}

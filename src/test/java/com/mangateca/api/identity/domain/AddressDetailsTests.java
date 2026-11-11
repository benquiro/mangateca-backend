package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AddressDetailsTests {

  private static final PhoneNumber PHONE = new PhoneNumber("+56912345678");

  @Test
  @DisplayName("data-model §4: el constructor recorta todos los textos")
  void shouldStripAllTexts() {
    AddressDetails details =
        new AddressDetails(
            "  Ana  ", PHONE, " Av. Siempre Viva 742 ", " Depto 5 ", " Providencia ",
            ChileanRegion.RM, " 7500000 ");

    assertThat(details.recipient()).isEqualTo("Ana");
    assertThat(details.street()).isEqualTo("Av. Siempre Viva 742");
    assertThat(details.complement()).isEqualTo("Depto 5");
    assertThat(details.commune()).isEqualTo("Providencia");
    assertThat(details.postalCode()).isEqualTo("7500000");
  }

  @Test
  @DisplayName("FR-007: recipient, street y commune de 1 caracter y de su maximo son validos")
  void shouldAcceptBoundaryLengths() {
    AddressDetails minimum = details("a", "a", "a");
    AddressDetails maximum = details("a".repeat(100), "a".repeat(150), "a".repeat(100));

    assertThat(minimum.recipient()).hasSize(1);
    assertThat(minimum.street()).hasSize(1);
    assertThat(minimum.commune()).hasSize(1);
    assertThat(maximum.recipient()).hasSize(100);
    assertThat(maximum.street()).hasSize(150);
    assertThat(maximum.commune()).hasSize(100);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  @DisplayName("FR-007: recipient, street o commune vacios tras recortar son invalidos")
  void shouldRejectEmptyTexts(String empty) {
    assertThatThrownBy(() -> details(empty, "Calle 1", "Providencia"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> details("Ana", empty, "Providencia"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> details("Ana", "Calle 1", empty))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("FR-007: recipient o commune de 101 y street de 151 caracteres son invalidos")
  void shouldRejectTooLongTexts() {
    assertThatThrownBy(() -> details("a".repeat(101), "Calle 1", "Providencia"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> details("Ana", "a".repeat(151), "Providencia"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> details("Ana", "Calle 1", "a".repeat(101)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("FR-007: complement de 100 caracteres es valido y de 101 invalido")
  void shouldLimitComplement() {
    assertThat(withOptional("a".repeat(100), null).complement()).hasSize(100);
    assertThatThrownBy(() -> withOptional("a".repeat(101), null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  @DisplayName("data-model §4: complement y postalCode vacios quedan null")
  void shouldTurnBlankOptionalsIntoNull(String blank) {
    AddressDetails details = withOptional(blank, blank);

    assertThat(details.complement()).isNull();
    assertThat(details.postalCode()).isNull();
  }

  @Test
  @DisplayName("FR-007: complement y postalCode null siguen null")
  void shouldKeepNullOptionals() {
    AddressDetails details = withOptional(null, null);

    assertThat(details.complement()).isNull();
    assertThat(details.postalCode()).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"123456", "12345678", "12a4567"})
  @DisplayName("FR-007: postalCode que no cumple ^[0-9]{7}$ es invalido")
  void shouldRejectInvalidPostalCode(String postalCode) {
    assertThatThrownBy(() -> withOptional(null, postalCode))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("FR-007: postalCode de 7 digitos es valido")
  void shouldAcceptPostalCode() {
    assertThat(withOptional(null, "1234567").postalCode()).isEqualTo("1234567");
  }

  @Test
  @DisplayName("data-model §4: phone y region no pueden ser nulos")
  void shouldRejectNullPhoneOrRegion() {
    assertThatThrownBy(
            () -> new AddressDetails("Ana", null, "Calle 1", null, "Providencia", ChileanRegion.RM, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new AddressDetails("Ana", PHONE, "Calle 1", null, "Providencia", null, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static AddressDetails details(String recipient, String street, String commune) {
    return new AddressDetails(recipient, PHONE, street, null, commune, ChileanRegion.RM, null);
  }

  private static AddressDetails withOptional(@Nullable String complement, @Nullable String postalCode) {
    return new AddressDetails(
        "Ana", PHONE, "Calle 1", complement, "Providencia", ChileanRegion.RM, postalCode);
  }
}

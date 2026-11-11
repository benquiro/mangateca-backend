package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AddressBookTests {

  private static final UUID USER = UUID.randomUUID();
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant NOW = Instant.parse("2026-02-01T00:00:00Z");

  @Test
  @DisplayName("FR-009: la primera direccion es la predeterminada aunque makeDefault sea false")
  void shouldMakeFirstAddressDefault() {
    AddressBook book = new AddressBook(USER, new ArrayList<>());

    ShippingAddress added = book.add(details("Ana"), false, NOW);

    assertThat(added.isDefault()).isTrue();
    assertThat(added.getUserId()).isEqualTo(USER);
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-010: add con makeDefault quita la marca a la predeterminada anterior")
  void shouldMoveDefaultOnAdd() {
    AddressBook book = new AddressBook(USER, new ArrayList<>());
    ShippingAddress first = book.add(details("Ana"), false, T0);

    ShippingAddress second = book.add(details("Beto"), true, NOW);

    assertThat(second.isDefault()).isTrue();
    assertThat(first.isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-010: add sin makeDefault con una predeterminada previa no la cambia")
  void shouldKeepDefaultOnAddWithoutFlag() {
    AddressBook book = new AddressBook(USER, new ArrayList<>());
    ShippingAddress first = book.add(details("Ana"), false, T0);

    ShippingAddress second = book.add(details("Beto"), false, NOW);

    assertThat(first.isDefault()).isTrue();
    assertThat(second.isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-008: con 10 direcciones add lanza AddressBookFullException y la libreta no cambia")
  void shouldRejectEleventhAddress() {
    List<ShippingAddress> existing = addresses(10);
    AddressBook book = new AddressBook(USER, existing);
    List<ShippingAddress> before = List.copyOf(book.addresses());

    assertThatThrownBy(() -> book.add(details("Once"), true, NOW))
        .isInstanceOf(AddressBookFullException.class);

    assertThat(book.addresses()).containsExactlyElementsOf(before);
    assertThat(before.getFirst().isDefault()).isTrue();
    assertInvariants(book);
  }

  @Test
  @DisplayName("data-model §6: update sin makeDefault sobre la predeterminada la conserva")
  void shouldKeepDefaultWhenUpdatingItWithoutFlag() {
    List<ShippingAddress> existing = addresses(2);
    AddressBook book = new AddressBook(USER, existing);
    ShippingAddress defaultAddress = existing.getFirst();

    ShippingAddress updated = book.update(defaultAddress.getId(), details("Nuevo"), false, NOW);

    assertThat(updated.isDefault()).isTrue();
    assertThat(updated.getRecipient()).isEqualTo("Nuevo");
    assertThat(updated.getUpdatedAt()).isEqualTo(NOW);
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-010: update con makeDefault sobre otra cambia la predeterminada")
  void shouldMoveDefaultOnUpdate() {
    List<ShippingAddress> existing = addresses(2);
    AddressBook book = new AddressBook(USER, existing);

    ShippingAddress updated = book.update(existing.get(1).getId(), details("Nuevo"), true, NOW);

    assertThat(updated.isDefault()).isTrue();
    assertThat(existing.getFirst().isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-010: makeDefault sobre la ya predeterminada no cambia nada ni su updatedAt")
  void shouldBeIdempotentOnMakeDefault() {
    List<ShippingAddress> existing = addresses(2);
    AddressBook book = new AddressBook(USER, existing);
    ShippingAddress defaultAddress = existing.getFirst();
    Instant updatedAt = defaultAddress.getUpdatedAt();

    ShippingAddress result = book.makeDefault(defaultAddress.getId(), NOW);

    assertThat(result).isSameAs(defaultAddress);
    assertThat(defaultAddress.isDefault()).isTrue();
    assertThat(defaultAddress.getUpdatedAt()).isEqualTo(updatedAt);
    assertThat(existing.get(1).isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-010: makeDefault sobre otra mueve la marca")
  void shouldMoveDefaultOnMakeDefault() {
    List<ShippingAddress> existing = addresses(3);
    AddressBook book = new AddressBook(USER, existing);

    ShippingAddress result = book.makeDefault(existing.get(2).getId(), NOW);

    assertThat(result.isDefault()).isTrue();
    assertThat(result.getUpdatedAt()).isEqualTo(NOW);
    assertThat(existing.getFirst().isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-011: eliminar una no predeterminada no cambia la predeterminada")
  void shouldKeepDefaultWhenRemovingOther() {
    List<ShippingAddress> existing = addresses(3);
    AddressBook book = new AddressBook(USER, existing);
    ShippingAddress defaultAddress = existing.getFirst();
    ShippingAddress other = existing.get(1);

    ShippingAddress removed = book.remove(other.getId(), NOW);

    assertThat(removed).isSameAs(other);
    assertThat(book.addresses()).doesNotContain(other).hasSize(2);
    assertThat(defaultAddress.isDefault()).isTrue();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-011 / R7: al eliminar la predeterminada hereda la de mayor createdAt")
  void shouldInheritDefaultByMostRecentCreatedAt() {
    ShippingAddress oldest = ShippingAddress.create(USER, details("A"), T0);
    ShippingAddress newest = ShippingAddress.create(USER, details("B"), T0.plusSeconds(20));
    ShippingAddress middle = ShippingAddress.create(USER, details("C"), T0.plusSeconds(10));
    AddressBook book = new AddressBook(USER, new ArrayList<>(List.of(oldest, newest, middle)));
    book.makeDefault(oldest.getId(), T0);

    book.remove(oldest.getId(), NOW);

    assertThat(newest.isDefault()).isTrue();
    assertThat(middle.isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("FR-011 / R7: con createdAt iguales desempata el mayor id")
  void shouldBreakTiesById() {
    ShippingAddress defaultAddress = ShippingAddress.create(USER, details("A"), T0);
    ShippingAddress tieOne = ShippingAddress.create(USER, details("B"), T0.plusSeconds(10));
    ShippingAddress tieTwo = ShippingAddress.create(USER, details("C"), T0.plusSeconds(10));
    AddressBook book =
        new AddressBook(USER, new ArrayList<>(List.of(defaultAddress, tieOne, tieTwo)));
    book.makeDefault(defaultAddress.getId(), T0);
    ShippingAddress expected = tieOne.getId().compareTo(tieTwo.getId()) > 0 ? tieOne : tieTwo;
    ShippingAddress other = expected == tieOne ? tieTwo : tieOne;

    book.remove(defaultAddress.getId(), NOW);

    assertThat(expected.isDefault()).isTrue();
    assertThat(other.isDefault()).isFalse();
    assertInvariants(book);
  }

  @Test
  @DisplayName("Edge Cases: eliminar la unica deja la libreta vacia")
  void shouldEmptyBookWhenRemovingOnlyAddress() {
    AddressBook book = new AddressBook(USER, new ArrayList<>());
    ShippingAddress only = book.add(details("Ana"), false, T0);

    book.remove(only.getId(), NOW);

    assertThat(book.addresses()).isEmpty();
    assertInvariants(book);
  }

  @Test
  @DisplayName("data-model §6: update, makeDefault y remove con id desconocido lanzan AddressNotInBookException")
  void shouldRejectUnknownId() {
    List<ShippingAddress> existing = addresses(2);
    AddressBook book = new AddressBook(USER, existing);
    UUID unknown = UUID.randomUUID();

    assertThatThrownBy(() -> book.update(unknown, details("X"), true, NOW))
        .isInstanceOf(AddressNotInBookException.class);
    assertThatThrownBy(() -> book.makeDefault(unknown, NOW))
        .isInstanceOf(AddressNotInBookException.class);
    assertThatThrownBy(() -> book.remove(unknown, NOW))
        .isInstanceOf(AddressNotInBookException.class);

    assertThat(book.addresses()).hasSize(2);
    assertThat(existing.getFirst().isDefault()).isTrue();
    assertInvariants(book);
  }

  /** Libreta de {@code count} direcciones creadas con instantes distintos; la primera es la predeterminada. */
  private static List<ShippingAddress> addresses(int count) {
    List<ShippingAddress> created = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      created.add(ShippingAddress.create(USER, details("Persona " + i), T0.plusSeconds(i)));
    }
    new AddressBook(USER, new ArrayList<>(created)).makeDefault(created.getFirst().getId(), T0);
    return created;
  }

  private static AddressDetails details(String recipient) {
    return new AddressDetails(
        recipient,
        new PhoneNumber("+56912345678"),
        "Calle 1",
        null,
        "Providencia",
        ChileanRegion.RM,
        null);
  }

  private static void assertInvariants(AddressBook book) {
    List<ShippingAddress> addresses = book.addresses();
    assertThat(addresses.size()).isLessThanOrEqualTo(AddressBook.MAX_ADDRESSES);
    long defaults = addresses.stream().filter(ShippingAddress::isDefault).count();
    assertThat(defaults).isEqualTo(addresses.isEmpty() ? 0 : 1);
  }
}

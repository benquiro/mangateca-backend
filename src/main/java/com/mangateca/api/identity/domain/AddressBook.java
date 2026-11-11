package com.mangateca.api.identity.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Libreta de direcciones de un usuario, cargada bajo el candado de su fila (R5). Aplica FR-008 a
 * FR-011 y es la unica clase que cambia la marca de predeterminada: tras cada operacion hay como
 * maximo {@link #MAX_ADDRESSES} direcciones y, si hay alguna, exactamente una predeterminada.
 */
public class AddressBook {

  public static final int MAX_ADDRESSES = 10;

  /** «Mas reciente» = mayor {@code (createdAt, id)} (R7). */
  private static final Comparator<ShippingAddress> RECENCY =
      Comparator.comparing(ShippingAddress::getCreatedAt).thenComparing(ShippingAddress::getId);

  private final UUID userId;
  private final List<ShippingAddress> addresses;

  public AddressBook(UUID userId, List<ShippingAddress> addresses) {
    this.userId = userId;
    this.addresses = new ArrayList<>(addresses);
  }

  /** Direcciones actuales, sin orden garantizado. */
  public List<ShippingAddress> addresses() {
    return Collections.unmodifiableList(addresses);
  }

  /**
   * Agrega una direccion. La primera es predeterminada aunque {@code makeDefault} sea falso
   * (FR-009); con {@code makeDefault}, la anterior deja de serlo (FR-010).
   */
  public ShippingAddress add(AddressDetails details, boolean makeDefault, Instant now) {
    if (addresses.size() >= MAX_ADDRESSES) {
      throw new AddressBookFullException();
    }
    ShippingAddress address = ShippingAddress.create(userId, details, now);
    boolean first = addresses.isEmpty();
    addresses.add(address);
    if (first || makeDefault) {
      moveDefaultTo(address, now);
    }
    return address;
  }

  /** Reemplaza los datos; {@code makeDefault = false} no desmarca la predeterminada actual. */
  public ShippingAddress update(UUID id, AddressDetails details, boolean makeDefault, Instant now) {
    ShippingAddress address = find(id);
    address.replaceDetails(details, now);
    if (makeDefault) {
      moveDefaultTo(address, now);
    }
    return address;
  }

  /** Marca la predeterminada; idempotente si ya lo era. */
  public ShippingAddress makeDefault(UUID id, Instant now) {
    ShippingAddress address = find(id);
    moveDefaultTo(address, now);
    return address;
  }

  /**
   * Quita una direccion. Si era la predeterminada y quedan otras, hereda la mas reciente (FR-011,
   * R7).
   */
  public ShippingAddress remove(UUID id, Instant now) {
    ShippingAddress address = find(id);
    addresses.remove(address);
    if (address.isDefault()) {
      addresses.stream().max(RECENCY).ifPresent(heir -> heir.markDefault(now));
    }
    return address;
  }

  private void moveDefaultTo(ShippingAddress target, Instant now) {
    if (target.isDefault()) {
      return;
    }
    for (ShippingAddress address : addresses) {
      if (address.isDefault()) {
        address.unmarkDefault(now);
      }
    }
    target.markDefault(now);
  }

  private ShippingAddress find(UUID id) {
    Optional<ShippingAddress> found =
        addresses.stream().filter(address -> address.getId().equals(id)).findFirst();
    return found.orElseThrow(AddressNotInBookException::new);
  }
}

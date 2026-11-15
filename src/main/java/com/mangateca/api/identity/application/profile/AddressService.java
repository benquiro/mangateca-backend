package com.mangateca.api.identity.application.profile;

import com.mangateca.api.identity.application.UserNotFoundException;
import com.mangateca.api.identity.domain.AddressBook;
import com.mangateca.api.identity.domain.AddressBookFullException;
import com.mangateca.api.identity.domain.AddressDetails;
import com.mangateca.api.identity.domain.AddressNotInBookException;
import com.mangateca.api.identity.domain.ShippingAddress;
import com.mangateca.api.identity.domain.ShippingAddressRepository;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Libreta de direcciones del usuario autenticado. Las mutaciones bloquean primero la fila del
 * usuario (R5) y aplican las reglas en {@link AddressBook}. Nunca registra direcciones ni
 * telefonos en los logs.
 */
@Service
@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
public class AddressService {

  private final UserRepository userRepository;
  private final ShippingAddressRepository addressRepository;
  private final Clock clock;

  public AddressService(
      UserRepository userRepository, ShippingAddressRepository addressRepository, Clock clock) {
    this.userRepository = userRepository;
    this.addressRepository = addressRepository;
    this.clock = clock;
  }

  /** Predeterminada primero y el resto de la mas reciente a la mas antigua (R7). */
  @Transactional(readOnly = true)
  public Page<ShippingAddress> list(UUID userId, Pageable pageable) {
    requireEnabledUser(userId);
    return addressRepository.findPageByUserId(userId, pageable);
  }

  /** Direccion propia; inexistente o ajena responde el mismo 404 (FR-013). */
  @Transactional(readOnly = true)
  public ShippingAddress get(UUID userId, UUID addressId) {
    requireEnabledUser(userId);
    return addressRepository
        .findByIdAndUserId(addressId, userId)
        .orElseThrow(AddressNotFoundException::new);
  }

  @Transactional
  public ShippingAddress create(UUID userId, AddressDetails details, boolean makeDefault) {
    AddressBook book = lockBook(userId);
    try {
      return addressRepository.save(book.add(details, makeDefault, clock.instant()));
    } catch (AddressBookFullException e) {
      throw new AddressLimitReachedException();
    }
  }

  @Transactional
  public ShippingAddress update(
      UUID userId, UUID addressId, AddressDetails details, boolean makeDefault) {
    AddressBook book = lockBook(userId);
    try {
      return book.update(addressId, details, makeDefault, clock.instant());
    } catch (AddressNotInBookException e) {
      throw new AddressNotFoundException();
    }
  }

  @Transactional
  public ShippingAddress makeDefault(UUID userId, UUID addressId) {
    AddressBook book = lockBook(userId);
    try {
      return book.makeDefault(addressId, clock.instant());
    } catch (AddressNotInBookException e) {
      throw new AddressNotFoundException();
    }
  }

  @Transactional
  public void delete(UUID userId, UUID addressId) {
    AddressBook book = lockBook(userId);
    try {
      addressRepository.delete(book.remove(addressId, clock.instant()));
    } catch (AddressNotInBookException e) {
      throw new AddressNotFoundException();
    }
  }

  /** Bloquea la fila del usuario y carga su libreta; ausente o deshabilitado responde 401. */
  private AddressBook lockBook(UUID userId) {
    userRepository
        .findByIdForUpdate(userId)
        .filter(User::isEnabled)
        .orElseThrow(UserNotFoundException::new);
    return new AddressBook(userId, addressRepository.findAllByUserId(userId));
  }

  private void requireEnabledUser(UUID userId) {
    userRepository.findById(userId).filter(User::isEnabled).orElseThrow(UserNotFoundException::new);
  }
}

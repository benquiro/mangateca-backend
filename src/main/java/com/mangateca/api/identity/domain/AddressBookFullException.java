package com.mangateca.api.identity.domain;

/** La libreta ya tiene {@link AddressBook#MAX_ADDRESSES} direcciones (FR-008). Sin datos del usuario. */
public class AddressBookFullException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public AddressBookFullException() {
    super("Address book is full");
  }
}

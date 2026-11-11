package com.mangateca.api.identity.domain;

/** La direccion no pertenece a la libreta del usuario. Sin datos del usuario. */
public class AddressNotInBookException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public AddressNotInBookException() {
    super("Address is not in the address book");
  }
}

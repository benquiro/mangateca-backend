package com.mangateca.api.identity.domain;

/** Cambio solicitado sobre el telefono del perfil: conservar, eliminar o reemplazar. */
public sealed interface PhoneChange {

  record Keep() implements PhoneChange {}

  record Remove() implements PhoneChange {}

  record Set(PhoneNumber phone) implements PhoneChange {}
}

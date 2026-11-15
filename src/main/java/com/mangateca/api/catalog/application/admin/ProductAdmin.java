package com.mangateca.api.catalog.application.admin;

import java.util.UUID;

/** Administrador que ejecuta una operación sobre productos: su id y el correo del token. */
public record ProductAdmin(UUID id, String email) {}

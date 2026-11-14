package com.mangateca.api.identity.domain;

import java.util.UUID;

/** Proyección del correo de un usuario, para resolver destinatarios por lote. */
public record UserEmail(UUID id, String email) {}

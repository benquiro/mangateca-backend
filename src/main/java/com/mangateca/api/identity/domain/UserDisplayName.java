package com.mangateca.api.identity.domain;

import java.util.UUID;

/** Proyección del nombre visible de un usuario, para resolver nombres por lote. */
public record UserDisplayName(UUID id, String displayName) {}

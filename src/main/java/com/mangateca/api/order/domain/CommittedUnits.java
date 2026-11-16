package com.mangateca.api.order.domain;

import java.util.UUID;

/** Unidades de una línea de la orden ya incluidas en solicitudes de devolución no rechazadas. */
public record CommittedUnits(UUID orderLineId, long quantity) {
}

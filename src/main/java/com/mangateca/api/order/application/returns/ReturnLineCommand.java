package com.mangateca.api.order.application.returns;

import java.util.UUID;

/** Unidades de una línea de la orden que el cliente quiere devolver. */
public record ReturnLineCommand(UUID orderLineId, int quantity) {
}

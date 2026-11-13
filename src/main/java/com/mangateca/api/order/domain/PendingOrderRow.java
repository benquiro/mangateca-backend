package com.mangateca.api.order.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Fila de la consulta de espera: orden pendiente y el instante desde el que espera (pago o creación). */
public record PendingOrderRow(UUID id, String status, BigDecimal total, int totalQuantity, Instant waitingSince) {

}

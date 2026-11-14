package com.mangateca.api.order.domain;

/** Fila de la consulta de conteos: órdenes pendientes en {@code status}. */
public record PendingCountRow(String status, long count) {

}

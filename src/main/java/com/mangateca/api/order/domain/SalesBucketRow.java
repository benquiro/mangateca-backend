package com.mangateca.api.order.domain;

import java.math.BigDecimal;

/** Fila de la consulta de ventas: cifras del intervalo número {@code bucket} (base 1, según los límites enviados). */
public record SalesBucketRow(int bucket, BigDecimal amount, long orders, long units) {

}

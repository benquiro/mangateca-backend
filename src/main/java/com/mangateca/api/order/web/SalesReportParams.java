package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.SalesGrouping;
import io.swagger.v3.oas.annotations.Parameter;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Parámetros de {@code GET /api/v1/admin/reports/sales}. Fecha mal formada o {@code groupBy} desconocido fallan en el
 * enlace de datos y responden 400 con su campo; el orden y la duración del rango los valida el servicio (400 en
 * {@code from}).
 */
@ParameterObject
public record SalesReportParams(
		@Parameter(description = "Inclusivo. Por defecto `to` − 29 días. Formato inválido => 400 en `from`.") @DateTimeFormat(
				iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
		@Parameter(description = "Inclusivo. Por defecto hoy. Se aceptan fechas futuras. Formato inválido => 400 en `to`.") @DateTimeFormat(
				iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
		@Parameter(description = "Por defecto DAY. Valor desconocido => 400 en `groupBy`.") @Nullable SalesGrouping groupBy) {
}

package com.mangateca.api.order.web;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Parámetros de {@code GET /api/v1/admin/reports/best-sellers}. Fecha mal formada o {@code limit} fuera de 1..50
 * responden 400 con su campo; el orden y la duración del rango los valida el servicio (400 en {@code from}).
 */
@ParameterObject
public record BestSellersReportParams(
		@Parameter(description = "Inclusivo. Por defecto `to` − 29 días. Formato inválido => 400 en `from`.") @DateTimeFormat(
				iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
		@Parameter(description = "Inclusivo. Por defecto hoy. Formato inválido => 400 en `to`.") @DateTimeFormat(
				iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
		@Parameter(description = "Fuera de 1..50 => 400 en `limit` (FR-012).", schema = @Schema(type = "integer", defaultValue = "10")) @Min(value = 1,
				message = "limit debe estar entre 1 y 50") @Max(value = 50, message = "limit debe estar entre 1 y 50") @Nullable Integer limit) {

	/** Cantidad por defecto de productos del ranking. */
	public static final int DEFAULT_LIMIT = 10;

	/** El {@code limit} pedido o {@value #DEFAULT_LIMIT} si no se indicó. */
	public int limitOrDefault() {
		return limit != null ? limit : DEFAULT_LIMIT;
	}

}

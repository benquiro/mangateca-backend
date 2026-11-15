package com.mangateca.api.order.web;

import com.mangateca.api.order.application.query.OrderSearchCriteria;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Filtros de {@code GET /api/v1/admin/orders} (research R8). Un estado desconocido o una fecha mal formada fallan en el
 * enlace de datos y responden 400 con su campo; {@code from} posterior a {@code to} responde 400 en {@code from}
 * ({@link ValidPeriod}). Los valores vacíos de {@code status} se ignoran y los repetidos cuentan una vez.
 */
@ParameterObject
@ValidPeriod
public record AdminOrderSearchParams(
		@Parameter(description = "Uno o más estados (`?status=PAID&status=SHIPPED`). Valor desconocido => 400 en `status`.") @Nullable List<@Nullable OrderStatus> status,
		@Parameter(description = "Texto contenido en el correo del cliente, sin distinguir mayúsculas. Más de 254 => 400 en `customer`.") @Size(
				max = 254, message = "customer debe tener como máximo 254 caracteres") @Nullable String customer,
		@Parameter(description = "Fecha de creación desde (inclusive, 00:00 America/Santiago). Formato inválido => 400 en `from`.") @DateTimeFormat(
				iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
		@Parameter(description = "Fecha de creación hasta (inclusive, todo el día en America/Santiago). Formato inválido => 400 en `to`. `from` posterior a `to` => 400 en `from`.") @DateTimeFormat(
				iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to) {

	/** Criterios con los estados deduplicados y sin vacíos; un {@code customer} en blanco no filtra. */
	public OrderSearchCriteria toCriteria() {
		EnumSet<OrderStatus> statuses = EnumSet.noneOf(OrderStatus.class);
		if (status != null) {
			status.stream().filter(Objects::nonNull).forEach(statuses::add);
		}
		String fragment = customer == null || customer.isBlank() ? null : customer;
		return new OrderSearchCriteria(statuses, fragment, from, to);
	}

}

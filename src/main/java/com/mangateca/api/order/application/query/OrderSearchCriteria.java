package com.mangateca.api.order.application.query;

import com.mangateca.api.order.domain.OrderStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Filtros combinables del listado administrativo (FR-007, data-model §5). {@code statuses} vacío = todos;
 * {@code customer} es un fragmento del correo; {@code from} y {@code to} son días completos e inclusivos en
 * {@link #STORE_ZONE} (research R9). {@code from} posterior a {@code to} → {@link IllegalArgumentException}.
 */
public record OrderSearchCriteria(Set<OrderStatus> statuses, @Nullable String customer, @Nullable LocalDate from,
		@Nullable LocalDate to) {

	/** Zona horaria de la tienda para interpretar los días del filtro. */
	public static final ZoneId STORE_ZONE = ZoneId.of("America/Santiago");

	public OrderSearchCriteria {
		statuses = Set.copyOf(statuses);
		if (from != null && to != null && from.isAfter(to)) {
			throw new IllegalArgumentException("\"desde\" posterior a \"hasta\"");
		}
	}

	/** Inicio inclusivo: 00:00 de {@code from} en la zona de la tienda ({@code atStartOfDay} resuelve los huecos). */
	public @Nullable Instant createdFrom() {
		return from == null ? null : from.atStartOfDay(STORE_ZONE).toInstant();
	}

	/** Fin exclusivo: 00:00 del día siguiente a {@code to} en la zona de la tienda. */
	public @Nullable Instant createdToExclusive() {
		return to == null ? null : to.plusDays(1).atStartOfDay(STORE_ZONE).toInstant();
	}

}

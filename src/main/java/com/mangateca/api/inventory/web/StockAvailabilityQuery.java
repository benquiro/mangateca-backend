package com.mangateca.api.inventory.web;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Parámetro de consulta {@code productIds}: entre 1 y 100 identificadores, contando los repetidos (Clarify 5). */
public record StockAvailabilityQuery(
		@NotEmpty(message = "debe contener entre 1 y 100 identificadores") @Size(max = 100,
				message = "debe contener entre 1 y 100 identificadores") List<@NotNull UUID> productIds) {

}

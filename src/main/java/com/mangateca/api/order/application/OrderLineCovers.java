package com.mangateca.api.order.application;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.mangateca.api.catalog.CatalogProducts;

/**
 * Completa las líneas de un {@link OrderDetail} con la portada actual de su producto en una sola consulta por pedido
 * (punto 19). La portada no se congela con la orden: si el producto ya no existe, la línea queda sin portada.
 */
@Component
public class OrderLineCovers {

	private final CatalogProducts catalogProducts;

	public OrderLineCovers(CatalogProducts catalogProducts) {
		this.catalogProducts = catalogProducts;
	}

	public OrderDetail apply(OrderDetail detail) {
		Set<UUID> productIds = detail.lines().stream().map(OrderDetail.Line::productId).collect(Collectors.toSet());
		Map<UUID, String> covers = this.catalogProducts.findCoverUrlsById(productIds);
		return detail.withCoverUrls(covers);
	}

}

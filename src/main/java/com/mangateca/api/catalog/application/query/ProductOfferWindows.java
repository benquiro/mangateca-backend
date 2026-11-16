package com.mangateca.api.catalog.application.query;

import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.domain.OfferWindow;
import com.mangateca.api.catalog.domain.ProductOffer;
import com.mangateca.api.catalog.domain.ProductOfferRepository;

/**
 * Ventanas de oferta (vigentes y futuras) de un lote de productos, en una sola consulta. Las entradas cacheadas
 * guardan ventanas y no precios resueltos (R5, SC-006): una oferta ya terminada no se carga porque no vuelve.
 */
@Service
@Transactional(readOnly = true)
public class ProductOfferWindows {

	private final ProductOfferRepository offers;

	private final Clock clock;

	public ProductOfferWindows(ProductOfferRepository offers, Clock clock) {
		this.offers = offers;
		this.clock = clock;
	}

	public Map<UUID, List<OfferWindow>> of(Collection<UUID> productIds) {
		if (productIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, List<OfferWindow>> byProduct = new HashMap<>();
		for (ProductOffer offer : this.offers.findNotEndedByProductIdIn(productIds, this.clock.instant())) {
			byProduct.computeIfAbsent(offer.getProductId(), id -> new java.util.ArrayList<>()).add(offer.window());
		}
		return byProduct;
	}

}

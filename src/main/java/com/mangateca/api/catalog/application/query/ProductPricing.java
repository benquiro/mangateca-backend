package com.mangateca.api.catalog.application.query;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.mangateca.api.catalog.domain.OfferWindow;

/**
 * Resuelve el precio efectivo con el reloj <em>al servir</em> la respuesta (R5, SC-006): una oferta deja de verse en el
 * instante exacto aunque la entrada cacheada se cargara antes.
 */
@Component
public class ProductPricing {

	private final Clock clock;

	public ProductPricing(Clock clock) {
		this.clock = clock;
	}

	public Priced resolve(long price, List<OfferWindow> windows) {
		return OfferWindow.active(windows, this.clock.instant())
			.map(window -> new Priced(window.salePrice(),
					new ActiveOffer(window.salePrice(), window.previousPrice(), window.endsAt())))
			.orElseGet(() -> new Priced(price, null));
	}

	/** Precio efectivo y oferta vigente (nula sin oferta). */
	public record Priced(long price, @Nullable ActiveOffer offer) {

	}

	public record ActiveOffer(long salePrice, long previousPrice, Instant endsAt) {

	}

}

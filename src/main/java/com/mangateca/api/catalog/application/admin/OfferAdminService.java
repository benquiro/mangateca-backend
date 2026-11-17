package com.mangateca.api.catalog.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.ProductOffer;
import com.mangateca.api.catalog.domain.ProductOfferRepository;
import com.mangateca.api.catalog.domain.ProductRepository;

/**
 * Gestión de las ofertas de un producto (FR-012). El solape se comprueba aquí (409 {@code offer-overlap}) y la
 * restricción de exclusión de la base de datos lo respalda ante dos peticiones concurrentes (SQLSTATE 23P01). Todo
 * cambio sube la generación del catálogo.
 */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class OfferAdminService {

	private final ProductOfferRepository offers;

	private final ProductRepository products;

	private final CatalogCache catalogCache;

	private final Clock clock;

	public OfferAdminService(ProductOfferRepository offers, ProductRepository products, CatalogCache catalogCache,
			Clock clock) {
		this.offers = offers;
		this.products = products;
		this.catalogCache = catalogCache;
		this.clock = clock;
	}

	/** Oferta con su estado de vigencia en el instante de la lectura. */
	public record OfferView(ProductOffer offer, boolean active) {

	}

	@Transactional(readOnly = true)
	public List<OfferView> list(UUID productId) {
		requireProduct(productId);
		Instant now = this.clock.instant();
		return this.offers.findByProductIdOrderByStartsAtAscIdAsc(productId)
			.stream()
			.map(offer -> new OfferView(offer, offer.isActiveAt(now)))
			.toList();
	}

	public OfferView create(UUID productId, long salePrice, long previousPrice, Instant startsAt, Instant endsAt) {
		requireProduct(productId);
		Instant now = this.clock.instant();
		ProductOffer offer = ProductOffer.create(productId, Money.clp(salePrice), Money.clp(previousPrice), startsAt,
				endsAt, now);
		requireNoOverlap(productId, offer.getId(), startsAt, endsAt);
		this.catalogCache.invalidateAfterCommit();
		return view(save(offer), now);
	}

	public OfferView update(UUID productId, UUID offerId, long salePrice, long previousPrice, Instant startsAt,
			Instant endsAt) {
		ProductOffer offer = find(productId, offerId);
		Instant now = this.clock.instant();
		// Antes de mutar la entidad gestionada: la consulta provocaría un auto-flush del cambio y la violación de la
		// restricción de exclusión saldría fuera del try/catch de save() (500 en vez de 409).
		requireNoOverlap(productId, offerId, startsAt, endsAt);
		offer.update(Money.clp(salePrice), Money.clp(previousPrice), startsAt, endsAt, now);
		this.catalogCache.invalidateAfterCommit();
		return view(save(offer), now);
	}

	public void delete(UUID productId, UUID offerId) {
		ProductOffer offer = find(productId, offerId);
		this.catalogCache.invalidateAfterCommit();
		this.offers.delete(offer);
		this.offers.flush();
	}

	private void requireProduct(UUID productId) {
		if (!this.products.existsById(productId)) {
			throw new CatalogNotFoundException();
		}
	}

	private ProductOffer find(UUID productId, UUID offerId) {
		return this.offers.findById(offerId)
			.filter(offer -> offer.getProductId().equals(productId))
			.orElseThrow(CatalogNotFoundException::new);
	}

	private void requireNoOverlap(UUID productId, UUID excludedId, Instant startsAt, Instant endsAt) {
		if (this.offers.existsOverlapping(productId, excludedId, startsAt, endsAt)) {
			throw new OfferOverlapException();
		}
	}

	private ProductOffer save(ProductOffer offer) {
		try {
			return this.offers.saveAndFlush(offer);
		}
		catch (DataIntegrityViolationException e) {
			boolean overlap = ConstraintNames.of(e).filter(ConstraintNames.OFFER_NO_OVERLAP::equals).isPresent()
					|| ConstraintNames.hasSqlState(e, ConstraintNames.EXCLUSION_VIOLATION);
			throw overlap ? new OfferOverlapException() : e;
		}
	}

	private static OfferView view(ProductOffer offer, Instant now) {
		return new OfferView(offer, offer.isActiveAt(now));
	}

}

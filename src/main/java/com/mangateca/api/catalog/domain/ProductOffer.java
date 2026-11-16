package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.mangateca.api.catalog.Money;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Oferta de un producto: precio de venta durante {@code [startsAt, endsAt)} y precio anterior que se muestra tachado.
 * Una oferta no cambia el precio guardado del producto; el precio efectivo se calcula al leer (R5). Las ofertas de un
 * mismo producto no se solapan (restricción de exclusión en la base de datos).
 */
@Entity
@Table(name = "product_offers")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProductOffer {

	@Id
	private UUID id;

	@Column(name = "product_id", nullable = false, updatable = false)
	private UUID productId;

	@Convert(converter = MoneyConverter.class)
	@Column(name = "sale_price", nullable = false, precision = 12, scale = 0)
	private Money salePrice;

	@Convert(converter = MoneyConverter.class)
	@Column(name = "previous_price", nullable = false, precision = 12, scale = 0)
	private Money previousPrice;

	@Column(name = "starts_at", nullable = false)
	private Instant startsAt;

	@Column(name = "ends_at", nullable = false)
	private Instant endsAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	@Column(name = "version", nullable = false)
	private long version;

	public static ProductOffer create(UUID productId, Money salePrice, Money previousPrice, Instant startsAt,
			Instant endsAt, Instant now) {
		ProductOffer offer = new ProductOffer();
		offer.id = UUID.randomUUID();
		offer.productId = Objects.requireNonNull(productId, "productId");
		offer.createdAt = now;
		offer.apply(salePrice, previousPrice, startsAt, endsAt, now);
		return offer;
	}

	public void update(Money salePrice, Money previousPrice, Instant startsAt, Instant endsAt, Instant now) {
		apply(salePrice, previousPrice, startsAt, endsAt, now);
	}

	/** Vigente en {@code at}: {@code startsAt <= at < endsAt}. */
	public boolean isActiveAt(Instant at) {
		return window().isActiveAt(at);
	}

	public OfferWindow window() {
		return new OfferWindow(this.salePrice.amount().longValueExact(), this.previousPrice.amount().longValueExact(),
				this.startsAt, this.endsAt);
	}

	private void apply(Money salePrice, Money previousPrice, Instant startsAt, Instant endsAt, Instant now) {
		Objects.requireNonNull(salePrice, "salePrice");
		Objects.requireNonNull(previousPrice, "previousPrice");
		Objects.requireNonNull(startsAt, "startsAt");
		Objects.requireNonNull(endsAt, "endsAt");
		if (previousPrice.compareTo(salePrice) <= 0) {
			throw new IllegalArgumentException("previousPrice must be greater than salePrice");
		}
		if (!endsAt.isAfter(startsAt)) {
			throw new IllegalArgumentException("endsAt must be after startsAt");
		}
		this.salePrice = salePrice;
		this.previousPrice = previousPrice;
		this.startsAt = startsAt;
		this.endsAt = endsAt;
		this.updatedAt = now;
	}

}

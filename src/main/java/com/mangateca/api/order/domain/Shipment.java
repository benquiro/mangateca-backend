package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;

/**
 * Datos de despacho embebidos en {@link Order} (FR-009..FR-012, data-model §3, research R5).
 */
@Embeddable
@Getter
public class Shipment {

	@Enumerated(EnumType.STRING)
	@Column(name = "shipment_carrier", length = 20)
	private Carrier carrier;

	@Column(name = "shipment_tracking_number", length = 40)
	private String trackingNumber;

	@Column(name = "shipped_at")
	private Instant shippedAt;

	protected Shipment() {
		// JPA
	}

	private Shipment(Carrier carrier, TrackingNumber trackingNumber, Instant shippedAt) {
		this.carrier = Objects.requireNonNull(carrier, "carrier");
		this.trackingNumber = Objects.requireNonNull(trackingNumber, "trackingNumber").value();
		this.shippedAt = Objects.requireNonNull(shippedAt, "shippedAt");
	}

	public static Shipment of(Carrier carrier, TrackingNumber trackingNumber, Instant shippedAt) {
		return new Shipment(carrier, trackingNumber, shippedAt);
	}

	public String trackingUrl() {
		return carrier.trackingUrl(new TrackingNumber(trackingNumber));
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof Shipment that
				&& carrier == that.carrier
				&& Objects.equals(trackingNumber, that.trackingNumber)
				&& Objects.equals(shippedAt, that.shippedAt);
	}

	@Override
	public int hashCode() {
		return Objects.hash(carrier, trackingNumber, shippedAt);
	}

}

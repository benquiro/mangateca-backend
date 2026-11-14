package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * Corrección inmutable de los datos de despacho de una orden {@code SHIPPED} (FR-022, FR-023, data-model §5).
 */
@Entity
@Table(name = "shipment_corrections")
@Getter
public class ShipmentCorrection {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	@Getter(AccessLevel.NONE)
	private Order order;

	@Column(nullable = false)
	private int sequence;

	@Column(name = "admin_id", nullable = false)
	private UUID adminId;

	@Column(name = "admin_email", nullable = false, length = AdminActor.MAX_EMAIL_LENGTH)
	private String adminEmail;

	@Enumerated(EnumType.STRING)
	@Column(name = "previous_carrier", length = 20)
	private @Nullable Carrier previousCarrier;

	@Column(name = "previous_tracking_number", length = 40)
	private @Nullable String previousTrackingNumber;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Carrier carrier;

	@Column(name = "tracking_number", nullable = false, length = 40)
	private String trackingNumber;

	@Column(name = "corrected_at", nullable = false)
	private Instant correctedAt;

	protected ShipmentCorrection() {
		// JPA
	}

	private ShipmentCorrection(Order order, int sequence, AdminActor by, @Nullable Carrier previousCarrier,
			@Nullable String previousTrackingNumber, Carrier carrier, TrackingNumber trackingNumber,
			Instant correctedAt) {
		this.id = UUID.randomUUID();
		this.order = Objects.requireNonNull(order, "order");
		this.sequence = sequence;
		Objects.requireNonNull(by, "by");
		this.adminId = by.id();
		this.adminEmail = by.email();
		if ((previousCarrier == null) != (previousTrackingNumber == null)) {
			throw new IllegalArgumentException("los valores anteriores deben estar ambos presentes o ambos nulos");
		}
		this.previousCarrier = previousCarrier;
		this.previousTrackingNumber = previousTrackingNumber;
		this.carrier = Objects.requireNonNull(carrier, "carrier");
		this.trackingNumber = Objects.requireNonNull(trackingNumber, "trackingNumber").value();
		this.correctedAt = Objects.requireNonNull(correctedAt, "correctedAt");
	}

	static ShipmentCorrection of(Order order, int sequence, AdminActor by, @Nullable Carrier previousCarrier,
			@Nullable String previousTrackingNumber, Carrier carrier, TrackingNumber trackingNumber,
			Instant correctedAt) {
		return new ShipmentCorrection(order, sequence, by, previousCarrier, previousTrackingNumber, carrier,
				trackingNumber, correctedAt);
	}

}

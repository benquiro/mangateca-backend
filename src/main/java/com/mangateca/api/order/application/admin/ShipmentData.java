package com.mangateca.api.order.application.admin;

import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.TrackingNumber;
import java.util.Objects;

/** Datos validados del despacho de una orden ({@code carrier} + {@code trackingNumber}). */
public record ShipmentData(Carrier carrier, TrackingNumber trackingNumber) {

	public ShipmentData {
		Objects.requireNonNull(carrier, "carrier");
		Objects.requireNonNull(trackingNumber, "trackingNumber");
	}

	/** Representación auditada {@code "<CARRIER> <guía>"} (≤ 61 caracteres). */
	public String auditValue() {
		return carrier.name() + " " + trackingNumber.value();
	}

}

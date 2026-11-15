package com.mangateca.api.order.application.admin;

import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.TrackingNumber;
import java.util.UUID;

/** Comando para corregir transportista y número de guía de una orden {@code SHIPPED} (FR-022). */
public record CorrectShipmentCommand(UUID orderId, Carrier carrier, TrackingNumber trackingNumber, AdminActor by) {
}

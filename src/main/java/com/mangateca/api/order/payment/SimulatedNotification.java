package com.mangateca.api.order.payment;

/** Notificación firmada generada por {@link SimulatedPaymentGateway} (R3, contracts/simulator.md). */
public record SimulatedNotification(String paymentId, String requestId, long ts, String signature, String body) {
}

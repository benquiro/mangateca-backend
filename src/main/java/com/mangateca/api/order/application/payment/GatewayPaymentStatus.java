package com.mangateca.api.order.application.payment;

/** Estado de un pago en la pasarela consultado mediante {@link PaymentGateway#findPayment(String)} (R1). */
public enum GatewayPaymentStatus {

	PENDING, APPROVED, DECLINED

}

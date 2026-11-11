package com.mangateca.api.order.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Puerto de la pasarela de pago (research R6). La única implementación es la simulada; una pasarela real necesitaría
 * estado intermedio y clave de idempotencia (fuera de alcance).
 */
public interface PaymentGateway {

	/**
	 * Cobra {@code amount} (CLP) por la orden con el medio de pago {@code paymentToken}, que nunca se guarda ni se
	 * registra.
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde o falla
	 */
	PaymentResult charge(UUID orderId, BigDecimal amount, String paymentToken);

}

package com.mangateca.api.order.application.payment;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Puerto de la pasarela de pago (research R1, FR-037). La única implementación es la simulada; un adaptador real se
 * puede añadir sin tocar el dominio.
 */
public interface PaymentGateway {

	/**
	 * Inicia el cobro de {@code amount} (CLP) para la orden con {@code idempotencyKey} y el token que nunca se guarda
	 * ni se registra (FR-018, FR-039).
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde o falla
	 */
	ChargeAccepted charge(ChargeRequest request);

	/**
	 * Consulta el estado actual del pago {@code paymentId} en la pasarela (FR-023). Vacío si la pasarela no lo conoce.
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde o falla
	 */
	Optional<GatewayPayment> findPayment(String paymentId);

	/**
	 * Reembolsa {@code amount} (CLP, el total de la orden) del pago con referencia {@code paymentReference} (research
	 * R4 de la 008, FR-036). La pasarela aprueba todo reembolso.
	 * @return la referencia del reembolso
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde o falla
	 */
	String refund(UUID orderId, String paymentReference, BigDecimal amount);

}

package com.mangateca.api.order.payment;

import com.mangateca.api.order.application.PaymentGateway;
import com.mangateca.api.order.application.PaymentResult;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Pasarela simulada (research R6): aprueba todo token salvo {@link #DECLINED_TOKEN}, que se rechaza siempre. La
 * referencia es {@code sim_<uuid>}. Nunca registra ni guarda el token (FR-010). Los reembolsos se aprueban siempre
 * (research R4 de la 008).
 */
@Component
public class SimulatedPaymentGateway implements PaymentGateway {

	public static final String DECLINED_TOKEN = "tok_declined";

	private static final String REFERENCE_PREFIX = "sim_";

	@Override
	public PaymentResult charge(UUID orderId, BigDecimal amount, String paymentToken) {
		String reference = REFERENCE_PREFIX + UUID.randomUUID();
		if (DECLINED_TOKEN.equals(paymentToken)) {
			return new PaymentResult.Declined(reference);
		}
		return new PaymentResult.Approved(reference);
	}

	@Override
	public String refund(UUID orderId, String paymentReference, BigDecimal amount) {
		return REFERENCE_PREFIX + UUID.randomUUID();
	}

}

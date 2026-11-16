package com.mangateca.api.order.application.returns;

import org.springframework.http.HttpStatus;

/** La pasarela no pudo reembolsar: la solicitud queda {@code REFUND_FAILED} y se reintenta con la misma llamada. */
public class ReturnRefundFailedException extends ReturnProblemException {

	private static final long serialVersionUID = 1L;

	public ReturnRefundFailedException() {
		super(HttpStatus.BAD_GATEWAY, "refund-failed",
				"La pasarela no pudo reembolsar; la solicitud queda con reembolso fallido y se puede reintentar.");
	}

}

package com.mangateca.api.order.domain;

/**
 * Motivo de cancelación: el cliente la canceló, venció el plazo de pago (research R9 de la 007) o la canceló un
 * administrador (008).
 */
public enum CancellationReason {

	CUSTOMER, EXPIRED, ADMIN

}

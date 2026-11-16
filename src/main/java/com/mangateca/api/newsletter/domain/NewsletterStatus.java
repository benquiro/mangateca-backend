package com.mangateca.api.newsletter.domain;

/** Estado de una suscripción al boletín (research R14). */
public enum NewsletterStatus {

	/** Esperando la confirmación del correo. */
	PENDING,

	/** Correo confirmado: aparece en el listado de administración. */
	CONFIRMED,

	/** Dada de baja: la fila no conserva el correo ni las credenciales. */
	UNSUBSCRIBED

}

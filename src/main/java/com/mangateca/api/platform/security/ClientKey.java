package com.mangateca.api.platform.security;

import java.util.Objects;

/**
 * Cliente sujeto a una cuota: una cuenta ({@code user:<sub>}) o una direccion ({@code ip:<addr>}). Nunca sale
 * del proceso: no se registra ni se usa como etiqueta (FR-008, FR-008a).
 */
record ClientKey(Quota quota, String client) {

	ClientKey {
		Objects.requireNonNull(quota, "quota");
		Objects.requireNonNull(client, "client");
		if (client.isBlank()) {
			throw new IllegalArgumentException("El cliente de la cuota no puede estar en blanco");
		}
	}

	static ClientKey address(Quota quota, String remoteAddr) {
		return new ClientKey(quota, "ip:" + remoteAddr);
	}

	static ClientKey account(String subject) {
		return new ClientKey(Quota.GENERAL, "user:" + subject);
	}

	/** Sin el cliente: evita que una traza o un log filtre la direccion o la cuenta. */
	@Override
	public String toString() {
		return "ClientKey[" + this.quota + "]";
	}

}

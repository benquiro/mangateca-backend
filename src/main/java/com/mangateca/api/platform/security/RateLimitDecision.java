package com.mangateca.api.platform.security;

/** Resultado de evaluar o consumir cuota: atendida o rechazada con el tiempo de espera (FR-005). */
public sealed interface RateLimitDecision permits RateLimitDecision.Allowed, RateLimitDecision.Rejected {

	Allowed ALLOWED = new Allowed();

	public record Allowed() implements RateLimitDecision {
	}

	/**
	 * @param retryAfterSeconds segundos hasta recuperar cuota, al menos 1
	 * @param firstRejection {@code true} en el primer rechazo tras una peticion atendida (log de FR-008a)
	 */
	public record Rejected(long retryAfterSeconds, boolean firstRejection) implements RateLimitDecision {

		public Rejected {
			if (retryAfterSeconds < 1) {
				throw new IllegalArgumentException("retryAfterSeconds debe ser al menos 1: " + retryAfterSeconds);
			}
		}

	}

}

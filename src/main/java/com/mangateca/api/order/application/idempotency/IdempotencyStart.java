package com.mangateca.api.order.application.idempotency;

import java.util.Objects;

/**
 * Decisión al iniciar una petición de pago con {@code Idempotency-Key} (FR-012…FR-014, research R7).
 */
public sealed interface IdempotencyStart
		permits IdempotencyStart.Proceed, IdempotencyStart.Replay, IdempotencyStart.InProgress,
		IdempotencyStart.Mismatch {

	record Proceed(boolean recoverAbandoned) implements IdempotencyStart {

		public Proceed() {
			this(false);
		}
	}

	record Replay(int status, String body) implements IdempotencyStart {

		public Replay {
			Objects.requireNonNull(body, "body");
		}
	}

	record InProgress() implements IdempotencyStart {
	}

	record Mismatch() implements IdempotencyStart {
	}

}

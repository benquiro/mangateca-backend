package com.mangateca.api.order.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Reloj de prueba que los IT de órdenes avanzan a mano (plazo de pago, orden de los listados). Es un bean compartido
 * por el contexto en caché: cada IT lo reinicia con {@code set(Instant.now())} en su {@code @BeforeEach}.
 */
public class MutableClock extends Clock {

	private final AtomicReference<Instant> instant = new AtomicReference<>(now());

	@Override
	public ZoneId getZone() {
		return ZoneOffset.UTC;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		throw new UnsupportedOperationException("MutableClock solo trabaja en UTC");
	}

	@Override
	public Instant instant() {
		return instant.get();
	}

	/** Fija el instante, truncado a milisegundos. */
	public void set(Instant value) {
		instant.set(value.truncatedTo(ChronoUnit.MILLIS));
	}

	public void advance(Duration duration) {
		instant.updateAndGet(current -> current.plus(duration));
	}

	private static Instant now() {
		return Instant.now().truncatedTo(ChronoUnit.MILLIS);
	}

}

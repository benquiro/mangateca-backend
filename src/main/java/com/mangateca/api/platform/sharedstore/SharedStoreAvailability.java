package com.mangateca.api.platform.sharedstore;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.stereotype.Component;

/**
 * Maquina de disponibilidad del almacen compartido (Redis) por instancia (T026, FR-013, FR-021, data-model §4).
 *
 * <p>
 * Al fallar un comando Redis pasa a {@code DOWN}, emite una unica linea WARN con {@code exception.type} y degrada
 * operaciones durante 5 s antes de permitir una prueba. Al recuperarse ejecuta primero los ganchos registrados
 * (vaciar caches locales y reproducir invalidaciones pendientes) y emite una unica linea WARN.
 */
@Component
public class SharedStoreAvailability {

	private static final Logger log = LoggerFactory.getLogger(SharedStoreAvailability.class);

	static final Duration RETRY_DELAY = Duration.ofSeconds(5);

	/** Operacion medida en {@code mangateca.shared_store.failures}. */
	public enum Operation {

		CACHE_GENERATION("cache_generation"),
		CACHE_INVALIDATION("cache_invalidation"),
		RATE_LIMIT("rate_limit");

		private final String tag;

		Operation(String tag) {
			this.tag = tag;
		}

		public String tag() {
			return this.tag;
		}

	}

	private final Clock clock;

	private final AtomicBoolean available = new AtomicBoolean(true);

	private final AtomicReference<Instant> retryAt = new AtomicReference<>(Instant.EPOCH);

	private final AtomicBoolean probeInFlight = new AtomicBoolean(false);

	private final CopyOnWriteArrayList<Runnable> recoveryHooks = new CopyOnWriteArrayList<>();

	private final @Nullable Counter transitionsDown;

	private final @Nullable Counter transitionsUp;

	private final Map<Operation, Counter> failureCounters = new EnumMap<>(Operation.class);

	@Autowired
	public SharedStoreAvailability(ObjectProvider<MeterRegistry> registryProvider,
			ObjectProvider<Clock> clockProvider) {
		this(registryProvider.getIfAvailable(), clockProvider.getIfAvailable(Clock::systemUTC));
	}

	SharedStoreAvailability(@Nullable MeterRegistry registry, Clock clock) {
		this.clock = clock;
		if (registry != null) {
			Gauge.builder("mangateca.shared_store.available", this.available, state -> state.get() ? 1.0 : 0.0)
				.description("1 si esta instancia ve el almacen compartido disponible; 0 si esta degradada")
				.register(registry);
			this.transitionsDown = Counter.builder("mangateca.shared_store.transitions")
				.description("Transiciones de disponibilidad del almacen compartido en esta instancia")
				.tag("state", "down")
				.register(registry);
			this.transitionsUp = Counter.builder("mangateca.shared_store.transitions")
				.description("Transiciones de disponibilidad del almacen compartido en esta instancia")
				.tag("state", "up")
				.register(registry);
			for (Operation operation : Operation.values()) {
				this.failureCounters.put(operation, Counter.builder("mangateca.shared_store.failures")
					.description("Comandos Redis fallidos u omitidos mientras el almacen esta no disponible")
					.tag("operation", operation.tag())
					.register(registry));
			}
		}
		else {
			this.transitionsDown = null;
			this.transitionsUp = null;
		}
	}

	public boolean isAvailable() {
		return this.available.get();
	}

	/** Registra una accion a ejecutar al pasar de {@code DOWN} a {@code UP}. */
	public void registerRecoveryHook(Runnable hook) {
		this.recoveryHooks.add(hook);
	}

	/**
	 * Ejecuta {@code action} contra Redis cuando esta disponible o al vencer el intervalo de reintento; si falla o
	 * esta degradado, cuenta el fallo y devuelve {@code fallback}.
	 */
	public <T> T execute(Operation operation, Supplier<T> action, Supplier<T> fallback) {
		boolean isProbe = false;
		if (!this.available.get()) {
			Instant now = this.clock.instant();
			if (now.isBefore(this.retryAt.get()) || !this.probeInFlight.compareAndSet(false, true)) {
				incrementFailure(operation);
				return fallback.get();
			}
			isProbe = true;
		}
		try {
			T result = action.get();
			if (!this.available.get() && this.available.compareAndSet(false, true)) {
				onRecovered();
			}
			return result;
		}
		catch (RuntimeException ex) {
			if (isRedisFailure(ex)) {
				onFailure(operation, ex);
				return fallback.get();
			}
			throw ex;
		}
		finally {
			if (isProbe) {
				this.probeInFlight.set(false);
			}
		}
	}

	private void onFailure(Operation operation, Throwable ex) {
		incrementFailure(operation);
		this.retryAt.set(this.clock.instant().plus(RETRY_DELAY));
		if (this.available.compareAndSet(true, false)) {
			if (this.transitionsDown != null) {
				this.transitionsDown.increment();
			}
			Throwable failure = unwrapRedisFailure(ex);
			log.atWarn()
				.addKeyValue("exception.type", failure.getClass().getName())
				.log("Almacén compartido no disponible: se degrada a base de datos y límite por instancia");
		}
	}

	private void onRecovered() {
		this.retryAt.set(Instant.EPOCH);
		for (Runnable hook : this.recoveryHooks) {
			hook.run();
		}
		if (this.transitionsUp != null) {
			this.transitionsUp.increment();
		}
		log.warn("Almacén compartido recuperado");
	}

	private void incrementFailure(Operation operation) {
		Counter counter = this.failureCounters.get(operation);
		if (counter != null) {
			counter.increment();
		}
	}

	static boolean isRedisFailure(Throwable throwable) {
		for (Throwable current = throwable; current != null; current = current.getCause()) {
			if (current instanceof RedisConnectionFailureException || current instanceof RedisSystemException
					|| current instanceof QueryTimeoutException) {
				return true;
			}
		}
		return false;
	}

	private static Throwable unwrapRedisFailure(Throwable throwable) {
		for (Throwable current = throwable; current != null; current = current.getCause()) {
			if (current instanceof RedisConnectionFailureException || current instanceof RedisSystemException
					|| current instanceof QueryTimeoutException) {
				return current;
			}
		}
		return throwable;
	}

}

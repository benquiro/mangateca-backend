package com.mangateca.api.platform.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;

import com.mangateca.api.platform.security.RateLimitDecision.Rejected;

/**
 * Limite de peticiones por cliente con ventana deslizante exacta (research R1): una peticion se atiende si hay
 * menos de {@code N} atendidas en la ventana de su cuota (60 s; 1 h para la recuperacion de contrasena). Solo cuentan las atendidas, asi que insistir no alarga el
 * bloqueo.
 * <p>
 * El estado es por instancia (FR-002a): con varias instancias cada una cuenta por separado. La memoria es
 * proporcional a los clientes activos (FR-002b): las ventanas inactivas durante su ventana se descartan en un barrido
 * amortizado como mucho cada 10 s. Toda lectura y escritura de una ventana ocurre dentro de
 * {@link ConcurrentHashMap#compute}, atomico por clave.
 */
final class RateLimiter {

	private static final long SWEEP_INTERVAL_MS = 10_000;

	private static final int INITIAL_CAPACITY = 8;

	private final RateLimitProperties properties;

	private final Clock clock;

	private final ConcurrentHashMap<ClientKey, ClientWindow> windows = new ConcurrentHashMap<>();

	private final ConcurrentHashMap<ScopedKey, ScopedWindow> scopedWindows = new ConcurrentHashMap<>();

	private final AtomicLong lastSweepMs;

	private final Map<Quota, Counter> rejections = new EnumMap<>(Quota.class);

	RateLimiter(RateLimitProperties properties, Clock clock, @Nullable MeterRegistry registry) {
		this.properties = properties;
		this.clock = clock;
		this.lastSweepMs = new AtomicLong(clock.millis());
		if (registry != null) {
			for (Quota quota : Quota.values()) {
				this.rejections.put(quota, Counter.builder("mangateca.rate_limit.rejections")
					.description("Peticiones rechazadas por exceder la cuota")
					.tag("quota", quota.tag())
					.register(registry));
			}
		}
	}

	RateLimitDecision tryAcquire(ClientKey key) {
		long now = this.clock.millis();
		sweepIfDue(now);
		int limit = this.properties.limitFor(key.quota());
		RateLimitDecision[] decision = new RateLimitDecision[1];
		this.windows.compute(key, (k, existing) -> {
			ClientWindow window = (existing != null) ? existing : new ClientWindow(limit);
			decision[0] = window.acquire(now, key.quota().windowMs());
			return window;
		});
		if (decision[0] instanceof Rejected) {
			Counter counter = this.rejections.get(key.quota());
			if (counter != null) {
				counter.increment();
			}
		}
		return decision[0];
	}

	/** Numero de ventanas en memoria; solo para tests. */
	int activeWindows() {
		return this.windows.size();
	}

	RateLimitDecision checkWindow(String scope, String rawKey, Duration window, int limit) {
		long windowMs = requireWindowParams(scope, rawKey, window, limit);
		long now = this.clock.millis();
		sweepIfDue(now);
		ScopedKey key = new ScopedKey(scope, sha256Hex(rawKey));
		RateLimitDecision[] decision = { RateLimitDecision.ALLOWED };
		this.scopedWindows.computeIfPresent(key, (k, existing) -> {
			decision[0] = existing.check(now, windowMs);
			return existing;
		});
		return decision[0];
	}

	RateLimitDecision consumeWindow(String scope, String rawKey, Duration window, int limit) {
		long windowMs = requireWindowParams(scope, rawKey, window, limit);
		long now = this.clock.millis();
		sweepIfDue(now);
		ScopedKey key = new ScopedKey(scope, sha256Hex(rawKey));
		RateLimitDecision[] decision = new RateLimitDecision[1];
		this.scopedWindows.compute(key, (k, existing) -> {
			ScopedWindow target = (existing != null && existing.window.limit == limit)
					? existing : new ScopedWindow(limit, windowMs);
			decision[0] = target.consume(now, windowMs);
			return target;
		});
		return decision[0];
	}

	void clearWindow(String scope, String rawKey) {
		if (scope == null || scope.isBlank() || rawKey == null || rawKey.isBlank()) {
			throw new IllegalArgumentException("scope y rawKey son obligatorios");
		}
		this.scopedWindows.remove(new ScopedKey(scope, sha256Hex(rawKey)));
	}

	private static long requireWindowParams(String scope, String rawKey, Duration window, int limit) {
		if (scope == null || scope.isBlank() || rawKey == null || rawKey.isBlank()) {
			throw new IllegalArgumentException("scope y rawKey son obligatorios");
		}
		if (window == null || window.isZero() || window.isNegative()) {
			throw new IllegalArgumentException("window debe ser positivo");
		}
		if (limit <= 0) {
			throw new IllegalArgumentException("limit debe ser positivo");
		}
		return window.toMillis();
	}

	private static String sha256Hex(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
		}
	}

	private void sweepIfDue(long now) {
		long last = this.lastSweepMs.get();
		if (now - last >= SWEEP_INTERVAL_MS && this.lastSweepMs.compareAndSet(last, now)) {
			for (ClientKey key : this.windows.keySet()) {
				this.windows.computeIfPresent(key, (k, window) -> (now - window.lastSeenMs >= k.quota().windowMs()) ? null : window);
			}
			for (ScopedKey key : this.scopedWindows.keySet()) {
				this.scopedWindows.computeIfPresent(key,
						(k, scoped) -> (now - scoped.window.lastSeenMs >= scoped.windowMs) ? null : scoped);
			}
		}
	}

	private record ScopedKey(String scope, String hashedKey) {
	}

	private static final class ScopedWindow {

		private final ClientWindow window;

		private final long windowMs;

		ScopedWindow(int limit, long windowMs) {
			this.window = new ClientWindow(limit);
			this.windowMs = windowMs;
		}

		RateLimitDecision check(long now, long windowMs) {
			this.window.evictExpired(now, windowMs);
			if (this.window.size < this.window.limit) {
				this.window.rejecting = false;
				return RateLimitDecision.ALLOWED;
			}
			return this.window.reject(now, windowMs);
		}

		RateLimitDecision consume(long now, long windowMs) {
			this.window.lastSeenMs = now;
			this.window.evictExpired(now, windowMs);
			if (this.window.size < this.window.limit) {
				this.window.append(now);
				this.window.rejecting = false;
				return RateLimitDecision.ALLOWED;
			}
			return this.window.reject(now, windowMs);
		}

	}

	/** Ventana de un cliente; solo se accede dentro de {@code compute}. */
	private static final class ClientWindow {

		private final int limit;

		private long[] timestamps;

		private int head;

		private int size;

		private long lastSeenMs;

		private boolean rejecting;

		ClientWindow(int limit) {
			this.limit = limit;
			this.timestamps = new long[Math.min(limit, INITIAL_CAPACITY)];
		}

		RateLimitDecision acquire(long now, long windowMs) {
			this.lastSeenMs = now;
			if (this.size < this.limit) {
				append(now);
				this.rejecting = false;
				return RateLimitDecision.ALLOWED;
			}
			long oldest = this.timestamps[this.head];
			if (now - oldest >= windowMs) {
				this.timestamps[this.head] = now;
				this.head = (this.head + 1) % this.timestamps.length;
				this.rejecting = false;
				return RateLimitDecision.ALLOWED;
			}
			long remaining = oldest + windowMs - now;
			long retryAfter = Math.max(1, (remaining + 999) / 1000);
			boolean first = !this.rejecting;
			this.rejecting = true;
			return new Rejected(retryAfter, first);
		}

		private RateLimitDecision reject(long now, long windowMs) {
			long oldest = this.timestamps[this.head];
			long remaining = oldest + windowMs - now;
			long retryAfter = Math.max(1, (remaining + 999) / 1000);
			boolean first = !this.rejecting;
			this.rejecting = true;
			return new Rejected(retryAfter, first);
		}

		private void evictExpired(long now, long windowMs) {
			while (this.size > 0 && now - this.timestamps[this.head] >= windowMs) {
				this.head = (this.head + 1) % this.timestamps.length;
				this.size--;
			}
		}

		private void append(long now) {
			if (this.size == this.timestamps.length) {
				long[] grown = new long[Math.min(this.limit, this.timestamps.length * 2)];
				for (int i = 0; i < this.size; i++) {
					grown[i] = this.timestamps[(this.head + i) % this.timestamps.length];
				}
				this.timestamps = grown;
				this.head = 0;
			}
			this.timestamps[(this.head + this.size) % this.timestamps.length] = now;
			this.size++;
		}

	}

}

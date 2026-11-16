package com.mangateca.api.platform.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.mangateca.api.platform.security.RateLimitDecision.Rejected;
import com.mangateca.api.platform.sharedstore.SharedStoreAvailability;
import com.mangateca.api.platform.sharedstore.SharedStoreAvailability.Operation;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Limitador de tasa coordinado entre instancias mediante ventana deslizante en Redis (T030, FR-011, FR-013,
 * data-model §3). Degrada de forma transparente al {@link RateLimiter} en memoria cuando el almacen compartido cae.
 */
public final class SharedRateLimiter {

	private static final DefaultRedisScript<String> RATE_LIMIT_SCRIPT = rateLimitScript();

	private static final String KEY_PREFIX = "mangateca:ratelimit:";

	private final RateLimiter fallback;

	private final RateLimitProperties properties;

	private final @Nullable StringRedisTemplate redis;

	private final @Nullable SharedStoreAvailability availability;

	private final Map<Quota, Counter> rejections = new EnumMap<>(Quota.class);

	private final Cache<String, Boolean> rejectingKeys = Caffeine.newBuilder()
		.expireAfterWrite(Duration.ofHours(1))
		.maximumSize(10_000)
		.build();

	private final String instanceNonce = UUID.randomUUID().toString().substring(0, 8);

	private final AtomicLong sequence = new AtomicLong();

	SharedRateLimiter(RateLimiter fallback, RateLimitProperties properties, @Nullable StringRedisTemplate redis,
			@Nullable SharedStoreAvailability availability, @Nullable MeterRegistry registry) {
		this.fallback = fallback;
		this.properties = properties;
		this.redis = redis;
		this.availability = availability;
		if (registry != null) {
			for (Quota quota : Quota.values()) {
				this.rejections.put(quota, Counter.builder("mangateca.rate_limit.rejections")
					.description("Peticiones rechazadas por exceder la cuota")
					.tag("quota", quota.tag())
					.register(registry));
			}
		}
	}

	/** Creates an in-memory instance for unit tests that bypass the Spring context. */
	public static SharedRateLimiter inMemory(Clock clock) {
		RateLimitProperties defaults = new RateLimitProperties(10, 120, 10, 20, 5, 5);
		return new SharedRateLimiter(new RateLimiter(defaults, clock, null), defaults, null, null, null);
	}

	RateLimitDecision tryAcquire(ClientKey key) {
		StringRedisTemplate template = this.redis;
		SharedStoreAvailability store = this.availability;
		if (template == null || store == null) {
			return this.fallback.tryAcquire(key);
		}
		return store.execute(Operation.RATE_LIMIT, () -> acquireInRedis(template, key),
				() -> this.fallback.tryAcquire(key));
	}

	/** Checks whether a keyed sliding window still has capacity without consuming a slot. */
	public RateLimitDecision checkWindow(String scope, String rawKey, Duration window, int limit) {
		return executeWindow(scope, rawKey, window, limit, "check");
	}

	/** Records an event in a keyed sliding window and returns whether it remains within limit. */
	public RateLimitDecision consumeWindow(String scope, String rawKey, Duration window, int limit) {
		return executeWindow(scope, rawKey, window, limit, "consume");
	}

	/** Clears all recorded events in a keyed sliding window. */
	public void clearWindow(String scope, String rawKey) {
		String redisKey = scopedRedisKey(scope, rawKey);
		this.rejectingKeys.invalidate(redisKey);
		StringRedisTemplate template = this.redis;
		SharedStoreAvailability store = this.availability;
		if (template == null || store == null) {
			this.fallback.clearWindow(scope, rawKey);
			return;
		}
		store.execute(Operation.RATE_LIMIT, () -> {
			template.delete(redisKey);
			return Boolean.TRUE;
		}, () -> {
			this.fallback.clearWindow(scope, rawKey);
			return Boolean.TRUE;
		});
	}

	private RateLimitDecision executeWindow(String scope, String rawKey, Duration window, int limit, String mode) {
		Objects.requireNonNull(window, "window");
		StringRedisTemplate template = this.redis;
		SharedStoreAvailability store = this.availability;
		if (template == null || store == null) {
			return "check".equals(mode)
					? this.fallback.checkWindow(scope, rawKey, window, limit)
					: this.fallback.consumeWindow(scope, rawKey, window, limit);
		}
		String redisKey = scopedRedisKey(scope, rawKey);
		return store.execute(
				Operation.RATE_LIMIT,
				() -> evalInRedis(template, redisKey, window.toMillis(), limit, mode, null, scope),
				() -> "check".equals(mode)
						? this.fallback.checkWindow(scope, rawKey, window, limit)
						: this.fallback.consumeWindow(scope, rawKey, window, limit));
	}

	private RateLimitDecision acquireInRedis(StringRedisTemplate template, ClientKey key) {
		return evalInRedis(
				template,
				redisKey(key),
				key.quota().windowMs(),
				this.properties.limitFor(key.quota()),
				"consume",
				key.quota(),
				key.quota().tag());
	}

	private RateLimitDecision evalInRedis(
			StringRedisTemplate template,
			String redisKey,
			long windowMs,
			int limit,
			String mode,
			@Nullable Quota quota,
			String label) {
		String memberNonce = this.instanceNonce + "-" + this.sequence.incrementAndGet();
		String result = template.execute(RATE_LIMIT_SCRIPT, List.of(redisKey), Long.toString(windowMs),
				Integer.toString(limit), memberNonce, mode);
		if (result == null) {
			throw new IllegalStateException("Script de rate limit sin resultado para " + label);
		}
		int separator = result.indexOf(':');
		if (separator <= 0) {
			throw new IllegalStateException("Formato inesperado de rate limit: " + result);
		}
		boolean allowed = "1".equals(result.substring(0, separator));
		if (allowed) {
			this.rejectingKeys.invalidate(redisKey);
			return RateLimitDecision.ALLOWED;
		}
		long retryAfter = Math.max(1L, Long.parseLong(result.substring(separator + 1)));
		if (quota != null) {
			Counter counter = this.rejections.get(quota);
			if (counter != null) {
				counter.increment();
			}
		}
		boolean first = this.rejectingKeys.asMap().putIfAbsent(redisKey, Boolean.TRUE) == null;
		return new Rejected(retryAfter, first);
	}

	private static String scopedRedisKey(String scope, String rawKey) {
		if (scope == null || scope.isBlank() || rawKey == null || rawKey.isBlank()) {
			throw new IllegalArgumentException("scope y rawKey son obligatorios");
		}
		return KEY_PREFIX + scope + ":" + sha256Hex(rawKey);
	}

	private static String redisKey(ClientKey key) {
		return KEY_PREFIX + key.quota().tag() + ":" + sha256Hex(key.client());
	}

	private static String sha256Hex(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 no disponible en la JVM", ex);
		}
	}

	private static DefaultRedisScript<String> rateLimitScript() {
		DefaultRedisScript<String> script = new DefaultRedisScript<>();
		script.setLocation(new ClassPathResource("redis/rate-limit.lua"));
		script.setResultType(String.class);
		return script;
	}

}

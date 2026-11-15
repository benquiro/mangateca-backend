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
import java.time.Duration;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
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
final class SharedRateLimiter {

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

	RateLimitDecision tryAcquire(ClientKey key) {
		StringRedisTemplate template = this.redis;
		SharedStoreAvailability store = this.availability;
		if (template == null || store == null) {
			return this.fallback.tryAcquire(key);
		}
		return store.execute(Operation.RATE_LIMIT, () -> acquireInRedis(template, key),
				() -> this.fallback.tryAcquire(key));
	}

	private RateLimitDecision acquireInRedis(StringRedisTemplate template, ClientKey key) {
		String redisKey = redisKey(key);
		long windowMs = key.quota().windowMs();
		int limit = this.properties.limitFor(key.quota());
		String memberNonce = this.instanceNonce + "-" + this.sequence.incrementAndGet();
		String result = template.execute(RATE_LIMIT_SCRIPT, List.of(redisKey), Long.toString(windowMs),
				Integer.toString(limit), memberNonce);
		if (result == null) {
			throw new IllegalStateException("Script de rate limit sin resultado para " + key.quota().tag());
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
		Counter counter = this.rejections.get(key.quota());
		if (counter != null) {
			counter.increment();
		}
		boolean first = this.rejectingKeys.asMap().putIfAbsent(redisKey, Boolean.TRUE) == null;
		return new Rejected(retryAfter, first);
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

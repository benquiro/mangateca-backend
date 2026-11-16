package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.mangateca.api.platform.security.RateLimitDecision.Allowed;
import com.mangateca.api.platform.security.RateLimitDecision.Rejected;

/**
 * Ventana deslizante exacta (research R1), barrido (R2) y métrica (FR-008) con reloj controlado.
 */
class RateLimiterTests {

	private static final ClientKey A = ClientKey.address(Quota.AUTH, "a");

	private final MutableClock clock = new MutableClock();

	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

	private RateLimiter limiter() {
		return new RateLimiter(new RateLimitProperties(3, 5, 10, 20, 5, 5), this.clock, this.registry);
	}

	@Test
	@DisplayName("FR-001 / FR-005: tres atendidas y la cuarta rechazada con Retry-After de 60 s")
	void shouldRejectBeyondQuota() {
		RateLimiter limiter = limiter();

		for (int i = 0; i < 3; i++) {
			assertThat(limiter.tryAcquire(A)).isInstanceOf(Allowed.class);
		}

		assertThat(limiter.tryAcquire(A)).isEqualTo(new Rejected(60, true));
	}

	@Test
	@DisplayName("Caso borde cambio de minuto: la ventana desliza, no se reinicia")
	void shouldSlideTheWindow() {
		RateLimiter limiter = limiter();
		this.clock.advance(Duration.ofSeconds(59));
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire(A);
		}

		this.clock.advance(Duration.ofSeconds(2));
		assertThat(limiter.tryAcquire(A)).isInstanceOf(Rejected.class);
		assertThat(((Rejected) limiter.tryAcquire(A)).retryAfterSeconds()).isEqualTo(58);

		this.clock.advance(Duration.ofSeconds(58));
		assertThat(limiter.tryAcquire(A)).isInstanceOf(Allowed.class);
	}

	@Test
	@DisplayName("012 R11: PASSWORD_RECOVERY usa una ventana de 1 h; AUTH sigue en 60 s")
	void shouldUseTheWindowOfEachQuota() {
		RateLimiter limiter = new RateLimiter(new RateLimitProperties(1, 1, 2, 20, 5, 5), this.clock, this.registry);
		ClientKey recovery = ClientKey.address(Quota.PASSWORD_RECOVERY, "a");
		limiter.tryAcquire(recovery);
		limiter.tryAcquire(recovery);
		limiter.tryAcquire(A);

		assertThat(limiter.tryAcquire(recovery)).isEqualTo(new Rejected(3600, true));
		this.clock.advance(Duration.ofSeconds(61));
		assertThat(limiter.tryAcquire(A)).isInstanceOf(Allowed.class);
		assertThat(limiter.tryAcquire(recovery)).isInstanceOf(Rejected.class);
		this.clock.advance(Duration.ofSeconds(3600 - 61));
		assertThat(limiter.tryAcquire(recovery)).isInstanceOf(Allowed.class);
	}

	@Test
	@DisplayName("FR-005: Retry-After = max(1, ceil((más antigua + 60 s - ahora) / 1 s))")
	void shouldComputeExactRetryAfter() {
		assertThat(retryAfterAt(Duration.ofMillis(59_500))).isEqualTo(1);
		assertThat(retryAfterAt(Duration.ofSeconds(30))).isEqualTo(30);
		assertThat(retryAfterAt(Duration.ofMillis(30_001))).isEqualTo(30);
	}

	private long retryAfterAt(Duration elapsed) {
		RateLimiter limiter = limiter();
		MutableClock local = this.clock;
		Instant start = local.instant();
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire(A);
		}
		local.set(start.plus(elapsed));
		long retry = ((Rejected) limiter.tryAcquire(A)).retryAfterSeconds();
		local.set(start);
		return retry;
	}

	@Test
	@DisplayName("SC-001 / US1-2: 1.000 intentos en un segundo dejan pasar 3 y los rechazos no alargan el bloqueo")
	void shouldAllowExactlyQuotaAndNotExtendTheBlock() {
		RateLimiter limiter = limiter();
		int allowed = 0;
		for (int i = 0; i < 1000; i++) {
			if (limiter.tryAcquire(A) instanceof Allowed) {
				allowed++;
			}
		}
		assertThat(allowed).isEqualTo(3);

		this.clock.advance(Duration.ofSeconds(60));

		assertThat(limiter.tryAcquire(A)).isInstanceOf(Allowed.class);
	}

	@Test
	@DisplayName("FR-008a: solo el primer rechazo tras una atendida es firstRejection")
	void shouldFlagOnlyFirstRejection() {
		RateLimiter limiter = limiter();
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire(A);
		}

		assertThat(((Rejected) limiter.tryAcquire(A)).firstRejection()).isTrue();
		assertThat(((Rejected) limiter.tryAcquire(A)).firstRejection()).isFalse();
		assertThat(((Rejected) limiter.tryAcquire(A)).firstRejection()).isFalse();

		this.clock.advance(Duration.ofSeconds(60));
		assertThat(limiter.tryAcquire(A)).isInstanceOf(Allowed.class);
		this.clock.advance(Duration.ofSeconds(1));
		for (int i = 0; i < 2; i++) {
			limiter.tryAcquire(A);
		}
		assertThat(((Rejected) limiter.tryAcquire(A)).firstRejection()).isTrue();
	}

	@Test
	@DisplayName("US1-3 / US1-4: clientes y cuotas distintos no se afectan; cada cuota usa su límite")
	void shouldIsolateClientsAndQuotas() {
		RateLimiter limiter = limiter();
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire(A);
		}
		assertThat(limiter.tryAcquire(A)).isInstanceOf(Rejected.class);

		assertThat(limiter.tryAcquire(ClientKey.address(Quota.AUTH, "b"))).isInstanceOf(Allowed.class);
		ClientKey general = ClientKey.address(Quota.GENERAL, "a");
		for (int i = 0; i < 5; i++) {
			assertThat(limiter.tryAcquire(general)).isInstanceOf(Allowed.class);
		}
		assertThat(limiter.tryAcquire(general)).isInstanceOf(Rejected.class);
	}

	@Test
	@DisplayName("FR-002b: el barrido descarta ventanas inactivas 60 s, como mucho cada 10 s")
	void shouldSweepInactiveWindows() {
		RateLimiter limiter = limiter();
		for (int i = 0; i < 1000; i++) {
			limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "ip-" + i));
		}
		assertThat(limiter.activeWindows()).isEqualTo(1000);

		this.clock.advance(Duration.ofSeconds(70));
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "fresh"));

		assertThat(limiter.activeWindows()).isEqualTo(1);
	}

	@Test
	@DisplayName("FR-002b: una ventana con actividad reciente no se descarta")
	void shouldKeepRecentWindows() {
		RateLimiter limiter = limiter();
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "stale"));
		this.clock.advance(Duration.ofSeconds(40));
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "recent"));
		this.clock.advance(Duration.ofSeconds(30));

		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "trigger"));

		assertThat(limiter.activeWindows()).isEqualTo(2);
	}

	@Test
	@DisplayName("FR-002b: el barrido no recorre el mapa dos veces con menos de 10 s de diferencia")
	void shouldSweepAtMostEveryTenSeconds() {
		RateLimiter limiter = limiter();
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "a"));
		this.clock.advance(Duration.ofSeconds(5));
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "b"));
		this.clock.advance(Duration.ofSeconds(56));
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "x1"));
		// t = 61 s: barrido; "a" (61 s) cae, "b" (56 s) sigue.
		assertThat(limiter.activeWindows()).isEqualTo(2);

		this.clock.advance(Duration.ofSeconds(5));
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "x2"));
		// t = 66 s: "b" ya cumple 61 s inactiva, pero el último barrido fue hace 5 s: no se recorre.
		assertThat(limiter.activeWindows()).isEqualTo(3);

		this.clock.advance(Duration.ofSeconds(6));
		limiter.tryAcquire(ClientKey.address(Quota.GENERAL, "x3"));
		// t = 72 s: pasaron 11 s desde el último barrido: "b" cae.
		assertThat(limiter.activeWindows()).isEqualTo(3);
	}

	@Test
	@DisplayName("FR-008: cada rechazo incrementa la métrica con la única etiqueta quota")
	void shouldCountRejectionsPerQuota() {
		RateLimiter limiter = limiter();
		for (int i = 0; i < 4; i++) {
			limiter.tryAcquire(A);
		}
		ClientKey general = ClientKey.address(Quota.GENERAL, "g");
		for (int i = 0; i < 7; i++) {
			limiter.tryAcquire(general);
		}

		assertThat(this.registry.get("mangateca.rate_limit.rejections").tag("quota", "auth").counter().count())
			.isEqualTo(1.0);
		assertThat(this.registry.get("mangateca.rate_limit.rejections").tag("quota", "general").counter().count())
			.isEqualTo(2.0);
		this.registry.get("mangateca.rate_limit.rejections")
			.counters()
			.forEach(counter -> assertThat(counter.getId().getTags()).hasSize(1));
	}

	@Test
	@DisplayName("FR-008: sin registro de métricas el límite funciona igual")
	void shouldWorkWithoutMeterRegistry() {
		RateLimiter limiter = new RateLimiter(new RateLimitProperties(1, 1, 10, 20, 5, 5), this.clock, null);

		assertThat(limiter.tryAcquire(A)).isInstanceOf(Allowed.class);
		assertThat(limiter.tryAcquire(A)).isInstanceOf(Rejected.class);
	}

	@Test
	@DisplayName("Concurrencia: 8 hilos x 100 intentos de una clave dejan pasar exactamente la cuota")
	void shouldNeverExceedQuotaUnderConcurrency() throws Exception {
		RateLimiter limiter = limiter();
		ExecutorService pool = Executors.newFixedThreadPool(8);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Integer>> futures = new ArrayList<>();
		for (int t = 0; t < 8; t++) {
			futures.add(pool.submit(() -> {
				start.await();
				int allowed = 0;
				for (int i = 0; i < 100; i++) {
					if (limiter.tryAcquire(A) instanceof Allowed) {
						allowed++;
					}
				}
				return allowed;
			}));
		}
		start.countDown();
		int allowed = 0;
		for (Future<Integer> future : futures) {
			allowed += future.get();
		}
		pool.shutdown();

		assertThat(allowed).isEqualTo(3);
	}

	@Test
	@DisplayName("H11: checkWindow does not consume quota; consumeWindow counts failures and clearWindow resets")
	void shouldSupportCheckConsumeAndClearForScopedWindows() {
		RateLimiter limiter = limiter();
		Duration window = Duration.ofMinutes(15);

		for (int i = 0; i < 10; i++) {
			assertThat(limiter.checkWindow("login-pair", "a@example.com|198.51.100.1", window, 5))
				.isInstanceOf(Allowed.class);
		}
		for (int i = 0; i < 5; i++) {
			assertThat(limiter.consumeWindow("login-pair", "a@example.com|198.51.100.1", window, 5))
				.isInstanceOf(Allowed.class);
		}

		RateLimitDecision blocked = limiter.checkWindow("login-pair", "a@example.com|198.51.100.1", window, 5);
		assertThat(blocked).isInstanceOf(Rejected.class);
		assertThat(((Rejected) blocked).retryAfterSeconds()).isEqualTo(900);
		assertThat(limiter.checkWindow("login-pair", "a@example.com|203.0.113.2", window, 5))
			.isInstanceOf(Allowed.class);

		limiter.clearWindow("login-pair", "a@example.com|198.51.100.1");
		assertThat(limiter.checkWindow("login-pair", "a@example.com|198.51.100.1", window, 5))
			.isInstanceOf(Allowed.class);
	}

	/** Reloj controlado por el test; el único mock permitido (Constitución VI). */
	static final class MutableClock extends Clock {

		private volatile Instant now = Instant.parse("2026-11-12T10:00:00Z");

		void advance(Duration duration) {
			this.now = this.now.plus(duration);
		}

		void set(Instant instant) {
			this.now = instant;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return this.now;
		}

	}

}

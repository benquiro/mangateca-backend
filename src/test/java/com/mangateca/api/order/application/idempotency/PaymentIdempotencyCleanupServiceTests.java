package com.mangateca.api.order.application.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.PaymentIdempotencyKeyRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class PaymentIdempotencyCleanupServiceTests {

	@Test
	@DisplayName("H24: purga claves de idempotencia expiradas en lotes de 1000 con transacciones separadas")
	void shouldPurgeExpiredKeysInBatchesOf1000() {
		PaymentIdempotencyKeyRepository repository = mock(PaymentIdempotencyKeyRepository.class);
		Instant now = Instant.parse("2026-11-15T12:00:00Z");
		Clock clock = Clock.fixed(now, ZoneOffset.UTC);
		PaymentProperties properties = new PaymentProperties("whsec-12345678901234567890123456789012",
				new PaymentProperties.Simulator(false, Duration.ZERO, null, 0),
				new PaymentProperties.Idempotency(Duration.ofDays(1), Duration.ofSeconds(30), false, "0 30 3 * * *"),
				new PaymentProperties.Timeouts(Duration.ofSeconds(2), Duration.ofSeconds(5)));
		AtomicInteger commits = new AtomicInteger();
		PlatformTransactionManager txManager = new CountingTransactionManager(commits);

		when(repository.deleteCreatedBeforeBatch(eq(now.minus(Duration.ofDays(1))), eq(1000))).thenReturn(1000, 1000, 0);

		PaymentIdempotencyCleanupService service = new PaymentIdempotencyCleanupService(repository, properties, clock,
				txManager);
		int deleted = service.purgeExpired();

		assertThat(deleted).isEqualTo(2000);
		assertThat(commits.get()).isEqualTo(3);
		verify(repository, times(3)).deleteCreatedBeforeBatch(any(), eq(1000));
	}

	private static final class CountingTransactionManager implements PlatformTransactionManager {

		private final AtomicInteger commits;

		private CountingTransactionManager(AtomicInteger commits) {
			this.commits = commits;
		}

		@Override
		public TransactionStatus getTransaction(TransactionDefinition definition) {
			return new SimpleTransactionStatus();
		}

		@Override
		public void commit(TransactionStatus status) {
			this.commits.incrementAndGet();
		}

		@Override
		public void rollback(TransactionStatus status) {
		}

	}

}

package com.mangateca.api.identity.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mangateca.api.identity.config.IdentityProperties;
import com.mangateca.api.identity.domain.RefreshTokenRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class RefreshTokenCleanupServiceTests {

	@Test
	@DisplayName("H24: desvincula y borra refresh tokens expirados en lotes de 1000 con transacciones separadas")
	void shouldUnlinkAndPurgeExpiredTokensInBatchesOf1000() {
		RefreshTokenRepository repository = mock(RefreshTokenRepository.class);
		Instant now = Instant.parse("2026-11-15T12:00:00Z");
		Clock clock = Clock.fixed(now, ZoneOffset.UTC);
		IdentityProperties properties = new IdentityProperties(new IdentityProperties.Jwt(null, null, null),
				Duration.ofMinutes(15), Duration.ofDays(7), null, null);
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		AtomicInteger commits = new AtomicInteger();
		PlatformTransactionManager txManager = new CountingTransactionManager(commits);
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		factory.registerSingleton("registry", (MeterRegistry) registry);

		when(repository.unlinkReplacedByForExpiredBeforeBatch(eq(now.minus(Duration.ofDays(7))), eq(1000)))
			.thenReturn(1000, 10);
		when(repository.deleteExpiredBeforeBatch(eq(now.minus(Duration.ofDays(7))), eq(1000))).thenReturn(1000, 120);

		RefreshTokenCleanupService service = new RefreshTokenCleanupService(repository, properties, clock,
				factory.getBeanProvider(MeterRegistry.class), txManager);
		int deleted = service.purgeExpired();

		assertThat(deleted).isEqualTo(1120);
		assertThat(commits.get()).isEqualTo(4);
		verify(repository, times(2)).unlinkReplacedByForExpiredBeforeBatch(any(), eq(1000));
		verify(repository, times(2)).deleteExpiredBeforeBatch(any(), eq(1000));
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

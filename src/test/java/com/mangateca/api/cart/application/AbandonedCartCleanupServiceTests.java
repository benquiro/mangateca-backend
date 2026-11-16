package com.mangateca.api.cart.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mangateca.api.cart.config.CartCleanupProperties;
import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartRepository;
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

class AbandonedCartCleanupServiceTests {

	@Test
	@DisplayName("H24: borra carritos abandonados en lotes de 1000 con transacciones separadas")
	void shouldPurgeAbandonedCartsInBatchesOf1000WithSeparateTransactions() {
		CartRepository repository = mock(CartRepository.class);
		Instant now = Instant.parse("2026-11-15T12:00:00Z");
		Clock clock = Clock.fixed(now, ZoneOffset.UTC);
		CartCleanupProperties properties = new CartCleanupProperties(true, Duration.ofDays(30), "0 45 3 * * *");
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		AtomicInteger commits = new AtomicInteger();
		PlatformTransactionManager txManager = new CountingTransactionManager(commits);
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		factory.registerSingleton("clock", clock);
		factory.registerSingleton("registry", (MeterRegistry) registry);

		when(repository.deleteInactiveBeforeBatch(eq(now.minus(Duration.ofDays(30))), eq(1000)))
			.thenReturn(1000, 1000, 250);

		AbandonedCartCleanupService service = new AbandonedCartCleanupService(repository, properties,
				factory.getBeanProvider(Clock.class), factory.getBeanProvider(MeterRegistry.class), txManager);
		int deleted = service.purgeAbandoned();

		assertThat(deleted).isEqualTo(2250);
		// 3 lotes de carritos de cliente + 1 de la regla de invitados caducados (feature 034, FR-019).
		assertThat(commits.get()).isEqualTo(4);
		verify(repository, times(3)).deleteInactiveBeforeBatch(any(), eq(1000));
		verify(repository).deleteExpiredGuestBatch(eq(now.minus(Cart.GUEST_TTL)), eq(1000));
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

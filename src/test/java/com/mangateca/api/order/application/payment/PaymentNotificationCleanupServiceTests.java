package com.mangateca.api.order.application.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.PaymentNotificationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class PaymentNotificationCleanupServiceTests {

	@Test
	@DisplayName("H28: purga notificaciones anteriores a retention (P30D) en lotes de 1000")
	void shouldPurgeExpiredNotificationsInBatchesOfOneThousand() {
		PaymentNotificationRepository repository = mock(PaymentNotificationRepository.class);
		Instant now = Instant.parse("2026-11-15T12:00:00Z");
		Clock clock = Clock.fixed(now, ZoneOffset.UTC);
		PaymentProperties properties = new PaymentProperties(
				"whsec-12345678901234567890123456789012",
				"fpsec-12345678901234567890123456789012",
				new PaymentProperties.Simulator(false, Duration.ZERO, null, 0),
				new PaymentProperties.Idempotency(Duration.ofDays(1), Duration.ofSeconds(30), false, "0 30 3 * * *"),
				new PaymentProperties.Timeouts(Duration.ofSeconds(2), Duration.ofSeconds(5)),
				new PaymentProperties.Notifications(Duration.ofDays(30), true, "0 45 3 * * *"));
		PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
		when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
		when(repository.deleteReceivedBeforeBatch(eq(now.minus(Duration.ofDays(30))), eq(1000)))
			.thenReturn(1000, 1000, 42);

		PaymentNotificationCleanupService service = new PaymentNotificationCleanupService(
				repository, properties, clock, txManager);
		int deleted = service.purgeExpired();

		assertThat(deleted).isEqualTo(2042);
		verify(repository, times(3)).deleteReceivedBeforeBatch(eq(now.minus(Duration.ofDays(30))), eq(1000));
		verify(txManager, times(3)).commit(any(TransactionStatus.class));
	}

}

package com.mangateca.api.cart.application;

import com.mangateca.api.cart.config.CartCleanupProperties;
import com.mangateca.api.cart.domain.CartRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Purga por lotes de 1000 en transacciones acotadas los carritos cuya ultima actividad supera la retencion (FR-010,
 * FR-011, H24).
 */
@Service
public class AbandonedCartCleanupService {

    private static final int BATCH_SIZE = 1000;

    private static final Logger log = LoggerFactory.getLogger(AbandonedCartCleanupService.class);

    private final CartRepository repository;
    private final CartCleanupProperties properties;
    private final Clock clock;
    private final @Nullable Counter counter;
    private final TransactionTemplate transaction;

    public AbandonedCartCleanupService(
            CartRepository repository,
            CartCleanupProperties properties,
            ObjectProvider<Clock> clockProvider,
            ObjectProvider<MeterRegistry> registryProvider,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clockProvider.getIfAvailable(Clock::systemUTC);
        MeterRegistry registry = registryProvider.getIfAvailable();
        this.counter = registry != null
                ? Counter.builder("mangateca.cart.abandoned.carts.cleaned")
                        .description("Carritos inactivos eliminados por el trabajo de limpieza")
                        .register(registry)
                : null;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public int purgeAbandoned() {
        Duration retention = properties.retention();
        Instant cutoff = clock.instant().minus(retention);
        int totalDeleted = 0;
        int batchDeleted;
        do {
            Integer deleted = transaction.execute(status -> {
                int count = repository.deleteInactiveBeforeBatch(cutoff, BATCH_SIZE);
                incrementAfterCommit(count);
                return count;
            });
            batchDeleted = deleted != null ? deleted : 0;
            totalDeleted += batchDeleted;
        }
        while (batchDeleted == BATCH_SIZE);
        log.info("Limpieza de carritos inactivos terminada: eliminados={}, retención={}", totalDeleted, retention);
        return totalDeleted;
    }

    private void incrementAfterCommit(int deleted) {
        if (deleted <= 0 || counter == null) {
            return;
        }
        Counter target = counter;
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            target.increment(deleted);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    target.increment(deleted);
                }
            }
        });
    }
}

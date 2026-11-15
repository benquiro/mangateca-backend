package com.mangateca.api.identity.application.auth;

import com.mangateca.api.identity.config.IdentityProperties;
import com.mangateca.api.identity.domain.RefreshTokenRepository;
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
 * Purga por lotes de 1000 en transacciones acotadas los refresh tokens cuya fecha de expiracion supera la retencion
 * (FR-008, FR-009, FR-011, H24).
 */
@Service
public class RefreshTokenCleanupService {

    private static final int BATCH_SIZE = 1000;

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupService.class);

    private final RefreshTokenRepository repository;
    private final IdentityProperties properties;
    private final Clock clock;
    private final @Nullable Counter counter;
    private final TransactionTemplate transaction;

    public RefreshTokenCleanupService(
            RefreshTokenRepository repository,
            IdentityProperties properties,
            Clock clock,
            ObjectProvider<MeterRegistry> registryProvider,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
        MeterRegistry registry = registryProvider.getIfAvailable();
        this.counter = registry != null
                ? Counter.builder("mangateca.identity.refresh.tokens.cleaned")
                        .description("Tokens de renovacion expirados eliminados por el trabajo de limpieza")
                        .register(registry)
                : null;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public int purgeExpired() {
        Duration retention = properties.refreshTokens().retention();
        Instant cutoff = clock.instant().minus(retention);
        int unlinkedBatch;
        do {
            Integer count = transaction.execute(
                    status -> repository.unlinkReplacedByForExpiredBeforeBatch(cutoff, BATCH_SIZE));
            unlinkedBatch = count != null ? count : 0;
        }
        while (unlinkedBatch == BATCH_SIZE);

        int totalDeleted = 0;
        int deletedBatch;
        do {
            Integer deleted = transaction.execute(status -> {
                int count = repository.deleteExpiredBeforeBatch(cutoff, BATCH_SIZE);
                incrementAfterCommit(count);
                return count;
            });
            deletedBatch = deleted != null ? deleted : 0;
            totalDeleted += deletedBatch;
        }
        while (deletedBatch == BATCH_SIZE);
        log.info("Limpieza de tokens de renovación expirados terminada: eliminados={}, retención={}", totalDeleted, retention);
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

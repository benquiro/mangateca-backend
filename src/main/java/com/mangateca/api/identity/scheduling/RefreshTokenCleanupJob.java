package com.mangateca.api.identity.scheduling;

import com.mangateca.api.identity.application.auth.RefreshTokenCleanupService;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Trabajo programado de limpieza de refresh tokens expirados (FR-008, FR-011). Sin {@code @Component}:
 * solo se registra cuando {@link IdentityCleanupSchedulingConfiguration} esta activa.
 */
public class RefreshTokenCleanupJob {

    private static final String REQUEST_ID_KEY = "requestId";

    private final RefreshTokenCleanupService service;

    public RefreshTokenCleanupJob(RefreshTokenCleanupService service) {
        this.service = service;
    }

    @Scheduled(cron = "${mangateca.identity.refresh-tokens.cleanup-cron:0 30 3 * * *}")
    @SchedulerLock(name = "refresh-token-cleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    public void run() {
        String previous = MDC.get(REQUEST_ID_KEY);
        boolean added = previous == null || previous.isBlank();
        if (added) {
            MDC.put(REQUEST_ID_KEY, UUID.randomUUID().toString());
        }
        try {
            service.purgeExpired();
        } finally {
            if (added) {
                if (previous == null) {
                    MDC.remove(REQUEST_ID_KEY);
                } else {
                    MDC.put(REQUEST_ID_KEY, previous);
                }
            }
        }
    }
}

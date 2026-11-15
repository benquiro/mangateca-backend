package com.mangateca.api.cart.scheduling;

import com.mangateca.api.cart.application.AbandonedCartCleanupService;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Trabajo programado de limpieza de carritos inactivos (FR-010, FR-011). Sin {@code @Component}: solo se
 * registra cuando {@link CartCleanupSchedulingConfiguration} habilita la programacion.
 */
public class AbandonedCartCleanupJob {

    private static final String REQUEST_ID_KEY = "requestId";

    private final AbandonedCartCleanupService service;

    public AbandonedCartCleanupJob(AbandonedCartCleanupService service) {
        this.service = service;
    }

    @Scheduled(cron = "${mangateca.cart.cleanup.cron:0 45 3 * * *}")
    @SchedulerLock(name = "abandoned-cart-cleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    public void run() {
        String previous = MDC.get(REQUEST_ID_KEY);
        boolean added = previous == null || previous.isBlank();
        if (added) {
            MDC.put(REQUEST_ID_KEY, UUID.randomUUID().toString());
        }
        try {
            service.purgeAbandoned();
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

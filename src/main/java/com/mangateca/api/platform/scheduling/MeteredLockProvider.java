package com.mangateca.api.platform.scheduling;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.jspecify.annotations.Nullable;

/**
 * Envuelve el {@link LockProvider} de ShedLock para contabilizar en {@code mangateca.scheduler.skipped} cada ejecucion
 * omitida porque otra instancia mantiene el bloqueo (T034, FR-016, FR-021, contracts/observability.md).
 */
final class MeteredLockProvider implements LockProvider {

	private final LockProvider delegate;

	private final @Nullable MeterRegistry registry;

	private final ConcurrentMap<String, Counter> skippedCounters = new ConcurrentHashMap<>();

	MeteredLockProvider(LockProvider delegate, @Nullable MeterRegistry registry) {
		this.delegate = delegate;
		this.registry = registry;
	}

	@Override
	public Optional<SimpleLock> lock(LockConfiguration lockConfiguration) {
		Optional<SimpleLock> acquired = this.delegate.lock(lockConfiguration);
		if (acquired.isEmpty()) {
			incrementSkipped(lockConfiguration.getName());
		}
		return acquired;
	}

	private void incrementSkipped(String taskName) {
		MeterRegistry meterRegistry = this.registry;
		if (meterRegistry == null) {
			return;
		}
		Counter counter = this.skippedCounters.computeIfAbsent(taskName,
				name -> Counter.builder("mangateca.scheduler.skipped")
					.description("Ejecuciones de tareas programadas omitidas por bloqueo distribuido activo")
					.tag("task", name)
					.register(meterRegistry));
		counter.increment();
	}

}

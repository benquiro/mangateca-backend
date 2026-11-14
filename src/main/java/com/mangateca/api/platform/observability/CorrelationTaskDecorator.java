package com.mangateca.api.platform.observability;

import java.util.Map;

import org.slf4j.MDC;

import org.springframework.core.task.TaskDecorator;

/**
 * Propaga el MDC al hilo asincrono que ejecuta un oyente; si no hay {@code requestId}, genera uno.
 */
class CorrelationTaskDecorator implements TaskDecorator {

	@Override
	public Runnable decorate(Runnable runnable) {
		Map<String, String> captured = MDC.getCopyOfContextMap();
		return () -> {
			Map<String, String> previous = MDC.getCopyOfContextMap();
			try {
				MDC.clear();
				if (captured != null) {
					MDC.setContextMap(captured);
				}
				if (MDC.get(CorrelationId.MDC_KEY) == null) {
					MDC.put(CorrelationId.MDC_KEY, CorrelationId.generate());
				}
				runnable.run();
			}
			finally {
				if (previous != null) {
					MDC.setContextMap(previous);
				}
				else {
					MDC.clear();
				}
			}
		};
	}

}

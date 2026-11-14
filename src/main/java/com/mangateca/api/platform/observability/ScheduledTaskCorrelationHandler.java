package com.mangateca.api.platform.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.slf4j.MDC;

import org.springframework.scheduling.support.ScheduledTaskObservationContext;

/**
 * Da a cada ejecucion programada su propio {@code requestId} en el MDC y restaura el anterior.
 */
class ScheduledTaskCorrelationHandler implements ObservationHandler<ScheduledTaskObservationContext> {

	private static final String PREVIOUS_KEY = ScheduledTaskCorrelationHandler.class.getName() + ".previous";

	@Override
	public boolean supportsContext(Observation.Context context) {
		return context instanceof ScheduledTaskObservationContext;
	}

	@Override
	public void onStart(ScheduledTaskObservationContext context) {
		String previous = MDC.get(CorrelationId.MDC_KEY);
		if (previous != null) {
			context.put(PREVIOUS_KEY, previous);
		}
		MDC.put(CorrelationId.MDC_KEY, CorrelationId.generate());
	}

	@Override
	public void onStop(ScheduledTaskObservationContext context) {
		String previous = context.get(PREVIOUS_KEY);
		if (previous != null) {
			MDC.put(CorrelationId.MDC_KEY, previous);
		}
		else {
			MDC.remove(CorrelationId.MDC_KEY);
		}
	}

}

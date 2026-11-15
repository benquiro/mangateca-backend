package com.mangateca.api.platform.observability;

import io.micrometer.observation.Observation;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;

/**
 * Manejador de trazas por defecto que redacta excepciones (FR-027): marca el paso con estado de error y el atributo
 * {@code exception.type} con el nombre de clase completo, sin mensaje ni evento de traza de pila.
 */
public class RedactingTracingObservationHandler extends DefaultTracingObservationHandler {

	public RedactingTracingObservationHandler(Tracer tracer) {
		super(tracer);
	}

	@Override
	public void onError(Observation.Context context) {
		TracingErrorRedactor.recordRedactedError(getTracer(), context.getError(), getRequiredSpan(context));
	}

	@Override
	public void onStop(Observation.Context context) {
		TracingErrorRedactor.recordRedactedError(getTracer(), context.getError(), getRequiredSpan(context));
		super.onStop(context);
	}

	@Override
	public void tagSpan(Observation.Context context, Span span) {
		TracingErrorRedactor.tagSpanRedacted(context, span);
	}

}

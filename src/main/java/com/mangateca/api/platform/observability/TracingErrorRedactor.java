package com.mangateca.api.platform.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.opentelemetry.api.trace.StatusCode;
import org.jspecify.annotations.Nullable;

/**
 * Helper compartido para redactar errores y atributos sensibles en todos los handlers de traza
 * (FR-026, FR-027).
 */
final class TracingErrorRedactor {

	private static final String EXCEPTION_TYPE = "exception.type";

	private static final String HTTP_URL = "http.url";

	private static final String ERROR_KEY = "ERROR";

	private TracingErrorRedactor() {
	}

	static void recordRedactedError(Tracer tracer, @Nullable Throwable error, @Nullable Span span) {
		if (error == null || span == null) {
			return;
		}
		String className = error.getClass().getName();
		span.tag(EXCEPTION_TYPE, className);
		Tracer.SpanInScope scope = tracer.withSpan(span);
		try {
			io.opentelemetry.api.trace.Span otelSpan = io.opentelemetry.api.trace.Span.current();
			if (otelSpan.getSpanContext().isValid()) {
				otelSpan.setStatus(StatusCode.ERROR);
				return;
			}
		}
		finally {
			scope.close();
		}
		span.error(new RedactedException());
	}

	static void tagSpanRedacted(Observation.Context context, Span span) {
		for (KeyValue keyValue : context.getAllKeyValues()) {
			if (!ERROR_KEY.equalsIgnoreCase(keyValue.getKey()) && !HTTP_URL.equals(keyValue.getKey())) {
				span.tag(keyValue.getKey(), keyValue.getValue());
			}
		}
	}

	private static final class RedactedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private RedactedException() {
			super(null, null, false, false);
		}

		@Override
		public Throwable fillInStackTrace() {
			return this;
		}

	}

}

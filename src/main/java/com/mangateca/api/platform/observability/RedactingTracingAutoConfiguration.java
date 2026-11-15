package com.mangateca.api.platform.observability;

import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.observation.transport.SenderContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;

/**
 * Autoconfiguración de handlers de trazado que redactan mensajes y pilas de excepciones antes de
 * registrar los handlers por defecto de Micrometer Tracing (FR-026, FR-027).
 */
@AutoConfiguration(before = MicrometerTracingAutoConfiguration.class,
		afterName = {
				"org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration",
				"org.springframework.boot.micrometer.tracing.autoconfigure.NoopTracerAutoConfiguration" })
public class RedactingTracingAutoConfiguration {

	@Bean
	@ConditionalOnBean(Tracer.class)
	@Order(MicrometerTracingAutoConfiguration.DEFAULT_TRACING_OBSERVATION_HANDLER_ORDER)
	static RedactingTracingObservationHandler redactingTracingObservationHandler(Tracer tracer) {
		return new RedactingTracingObservationHandler(tracer);
	}

	@Bean
	@ConditionalOnBean({ Tracer.class, Propagator.class })
	@Order(MicrometerTracingAutoConfiguration.RECEIVER_TRACING_OBSERVATION_HANDLER_ORDER)
	static PropagatingReceiverTracingObservationHandler<ReceiverContext<Object>> redactingReceiverTracingObservationHandler(
			Tracer tracer, Propagator propagator) {
		return new PropagatingReceiverTracingObservationHandler<>(tracer, propagator) {
			@Override
			public void onError(ReceiverContext<Object> context) {
				TracingErrorRedactor.recordRedactedError(getTracer(), context.getError(), getRequiredSpan(context));
			}

			@Override
			public void onStop(ReceiverContext<Object> context) {
				TracingErrorRedactor.recordRedactedError(getTracer(), context.getError(), getRequiredSpan(context));
				super.onStop(context);
			}

			@Override
			public void tagSpan(ReceiverContext<Object> context, Span span) {
				TracingErrorRedactor.tagSpanRedacted(context, span);
			}
		};
	}

	@Bean
	@ConditionalOnBean({ Tracer.class, Propagator.class })
	@Order(MicrometerTracingAutoConfiguration.SENDER_TRACING_OBSERVATION_HANDLER_ORDER)
	static PropagatingSenderTracingObservationHandler<SenderContext<Object>> redactingSenderTracingObservationHandler(
			Tracer tracer, Propagator propagator) {
		return new PropagatingSenderTracingObservationHandler<>(tracer, propagator) {
			@Override
			public void onError(SenderContext<Object> context) {
				TracingErrorRedactor.recordRedactedError(getTracer(), context.getError(), getRequiredSpan(context));
			}

			@Override
			public void onStop(SenderContext<Object> context) {
				TracingErrorRedactor.recordRedactedError(getTracer(), context.getError(), getRequiredSpan(context));
				super.onStop(context);
			}

			@Override
			public void tagSpan(SenderContext<Object> context, Span span) {
				TracingErrorRedactor.tagSpanRedacted(context, span);
			}
		};
	}

}

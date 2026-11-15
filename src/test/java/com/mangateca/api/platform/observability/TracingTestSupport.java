package com.mangateca.api.platform.observability;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** T041: configuración de prueba con exportador de trazas en memoria y utilidades de consulta. */
@TestConfiguration(proxyBeanMethods = false)
public class TracingTestSupport {

	@Bean
	InMemorySpanExporter inMemorySpanExporter() {
		return InMemorySpanExporter.create();
	}

	@Bean
	SpanInspector spanInspector(InMemorySpanExporter exporter, ObjectProvider<SdkTracerProvider> tracerProvider) {
		return new SpanInspector(exporter, tracerProvider);
	}

	/** Inspecciona los pasos exportados en memoria tras vaciar el procesador por lotes. */
	public static final class SpanInspector {

		private final InMemorySpanExporter exporter;

		private final ObjectProvider<SdkTracerProvider> tracerProvider;

		SpanInspector(InMemorySpanExporter exporter, ObjectProvider<SdkTracerProvider> tracerProvider) {
			this.exporter = exporter;
			this.tracerProvider = tracerProvider;
		}

		public void reset() {
			flush();
			this.exporter.reset();
		}

		public void flush() {
			SdkTracerProvider provider = this.tracerProvider.getIfAvailable();
			if (provider != null) {
				provider.forceFlush().join(5, TimeUnit.SECONDS);
			}
		}

		public List<SpanData> all() {
			flush();
			return List.copyOf(this.exporter.getFinishedSpanItems());
		}

		public List<SpanData> byTraceId(String traceId) {
			return all().stream().filter(span -> traceId.equals(span.getTraceId())).toList();
		}

		public List<SpanData> byName(String name) {
			return all().stream().filter(span -> name.equals(span.getName())).toList();
		}

		public List<SpanData> byAttribute(String key, String value) {
			return all().stream().filter(span -> value.equals(attr(span, key))).toList();
		}

		public Optional<SpanData> firstByNameAndAttribute(String name, String key, String value) {
			return all().stream()
				.filter(span -> name.equals(span.getName()) && value.equals(attr(span, key)))
				.findFirst();
		}

		public static @Nullable String attr(SpanData span, String key) {
			Object raw = span.getAttributes().get(AttributeKey.stringKey(key));
			if (raw != null) {
				return raw.toString();
			}
			for (var entry : span.getAttributes().asMap().entrySet()) {
				if (key.equals(entry.getKey().getKey()) && entry.getValue() != null) {
					return entry.getValue().toString();
				}
			}
			return null;
		}

	}

}

package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.metrics.export.MetricExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/** FR-031 / US3-6: degradación limpia cuando el colector no está disponible o no hay endpoint configurado. */
class TracingExporterUnavailableIT {

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = "management.tracing.sampling.probability=1.0")
	@AutoConfigureRestTestClient
	@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
	@DisplayName("Con endpoint OTLP apuntando a puerto cerrado")
	class ClosedPortCollector {

		private static final int CLOSED_PORT = findFreePort();

		@DynamicPropertySource
		static void registerClosedEndpoint(DynamicPropertyRegistry registry) {
			registry.add("management.opentelemetry.tracing.export.otlp.endpoint",
					() -> "http://127.0.0.1:" + CLOSED_PORT + "/v1/traces");
		}

		@Autowired
		private RestTestClient client;

		@Autowired
		private ObjectProvider<SpanExporter> spanExporters;

		@Autowired
		private ObjectProvider<MetricExporter> metricExporters;

		@Autowired
		private ObjectProvider<LogRecordExporter> logExporters;

		@Test
		@DisplayName("FR-031: la API responde 200 sin error al cliente aunque el colector OTLP esté caído")
		void shouldServeRequestsNormallyWhenCollectorIsDown() {
			assertThat(this.spanExporters.orderedStream().toList()).hasSize(1);
			assertThat(this.metricExporters.orderedStream().toList()).isEmpty();
			assertThat(this.logExporters.orderedStream().toList()).isEmpty();

			for (int i = 0; i < 5; i++) {
				EntityExchangeResult<String> result = this.client.get()
					.uri("/api/v1/products")
					.exchange()
					.returnResult(String.class);
				assertThat(result.getStatus().value()).isEqualTo(200);
			}
		}

		private static int findFreePort() {
			try (ServerSocket socket = new ServerSocket(0)) {
				return socket.getLocalPort();
			}
			catch (IOException ex) {
				throw new IllegalStateException(ex);
			}
		}

	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
	@AutoConfigureRestTestClient
	@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Sin endpoint OTLP configurado")
	class UnconfiguredEndpoint {

		@Autowired
		private RestTestClient client;

		@Autowired
		private ObjectProvider<SpanExporter> spanExporters;

		@Test
		@DisplayName("FR-031: sin endpoint no hay exportador OTLP y los logs ECS conservan el identificador de traza")
		void shouldNotCreateExporterAndStillLogTraceId(CapturedOutput output) {
			assertThat(this.spanExporters.orderedStream().toList()).isEmpty();

			EntityExchangeResult<String> result = this.client.get()
				.uri("/api/v1/products")
				.header("X-Request-Id", "no-otel-endpoint-1")
				.exchange()
				.returnResult(String.class);
			assertThat(result.getStatus().value()).isEqualTo(200);

			await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
				var lines = LogLines.withRequestId(output, "no-otel-endpoint-1");
				assertThat(lines).isNotEmpty();
				assertThat(lines).anyMatch(line -> hasHexTraceId(line));
			});
		}

		private static boolean hasHexTraceId(tools.jackson.databind.JsonNode line) {
			String candidate = LogLines.field(line, "traceId");
			return candidate != null && candidate.matches("[0-9a-f]{32}");
		}

	}

}

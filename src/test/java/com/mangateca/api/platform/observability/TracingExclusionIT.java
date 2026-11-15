package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.platform.observability.TracingTestSupport.SpanInspector;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.RestTestClient;

/** FR-028 / FR-030: rutas operativas y seguridad excluidas de trazas, y muestreo 0 descarta traza completa. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "management.tracing.sampling.probability=1.0",
				"mangateca.observability.metrics.password=exclusion-secret" })
@AutoConfigureMetrics
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class })
class TracingExclusionIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private SpanInspector spans;

	@BeforeEach
	void resetSpans() {
		this.spans.reset();
	}

	@Test
	@DisplayName("FR-030: /actuator/**, /v3/api-docs y /swagger-ui/index.html no producen pasos ni hay pasos de Security")
	void shouldExcludeOperationalPathsAndSecurityFilters() {
		String basic = "Basic " + java.util.Base64.getEncoder().encodeToString("metrics:exclusion-secret".getBytes());

		assertThat(this.client.get().uri("/actuator/health").exchange().returnResult(String.class).getStatus().value())
			.isEqualTo(200);
		assertThat(this.client.get()
			.uri("/actuator/prometheus")
			.header("Authorization", basic)
			.exchange()
			.returnResult(String.class)
			.getStatus()
			.value()).isEqualTo(200);
		assertThat(this.client.get().uri("/v3/api-docs").exchange().returnResult(String.class).getStatus().value())
			.isEqualTo(200);
		assertThat(this.client.get()
			.uri("/swagger-ui/index.html")
			.exchange()
			.returnResult(String.class)
			.getStatus()
			.value()).isIn(200, 302);

		List<SpanData> recorded = this.spans.all();
		assertThat(recorded).noneSatisfy(span -> {
			String uri = SpanInspector.attr(span, "uri");
			String target = String.valueOf(uri) + " " + span.getName();
			assertThat(target).containsAnyOf("/actuator", "/v3/api-docs", "/swagger-ui");
		});
		assertThat(recorded)
			.noneMatch(span -> span.getName().toLowerCase().contains("security"));
	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = "management.tracing.sampling.probability=0.0")
	@AutoConfigureRestTestClient
	@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class })
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Muestreo 0.0")
	class ZeroSampling {

		@Autowired
		private RestTestClient nestedClient;

		@Autowired
		private TestTokens nestedTokens;

		@Autowired
		private JdbcClient nestedJdbc;

		@Autowired
		private SpanInspector nestedSpans;

		@Test
		@DisplayName("FR-028: con muestreo 0 una petición con evento asíncrono no exporta ni raíz ni oyente")
		void shouldDropWholeTraceIncludingAsyncListener(CapturedOutput output) {
			this.nestedSpans.reset();
			ObservabilityTestSupport support = new ObservabilityTestSupport(this.nestedClient, this.nestedTokens,
					this.nestedJdbc);

			UUID productId = support.createProduct("sample-zero-1");

			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(LogLines.withRequestId(output, "sample-zero-1"))
				.anyMatch(line -> {
					String msg = LogLines.field(line, "message");
					return msg != null && msg.contains("Stock level initialized for product " + productId);
				}));

			assertThat(this.nestedSpans.all()).isEmpty();
		}

	}

}

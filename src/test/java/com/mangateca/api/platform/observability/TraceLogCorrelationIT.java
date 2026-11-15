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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/** FR-025 / US3-3: correlación de logs JSON ECS con requestId, traceId y spanId de la traza exportada. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "management.tracing.sampling.probability=1.0")
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class })
@ExtendWith(OutputCaptureExtension.class)
class TraceLogCorrelationIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private SpanInspector spans;

	@BeforeEach
	void resetSpans() {
		this.spans.reset();
	}

	@Test
	@DisplayName("FR-025: cada línea ECS de la petición y de su oyente asíncrono incluye requestId, traceId y spanId coherentes")
	void shouldIncludeRequestIdTraceIdAndSpanIdInEcsLogs(CapturedOutput output) {
		ObservabilityTestSupport support = new ObservabilityTestSupport(this.client, this.tokens, this.jdbc);
		UUID productId = support.createProduct("ecs-trace-1");

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			List<JsonNode> lines = LogLines.withRequestId(output, "ecs-trace-1");
			assertThat(lines).isNotEmpty();
			assertThat(lines).anyMatch(line -> {
				String message = LogLines.field(line, "message");
				return message != null && message.contains("Stock level initialized for product " + productId);
			});
		});

		List<JsonNode> lines = LogLines.withRequestId(output, "ecs-trace-1");
		assertThat(lines).allSatisfy(line -> {
			assertThat(LogLines.field(line, "requestId")).isEqualTo("ecs-trace-1");
			assertThat(LogLines.field(line, "traceId")).matches("[0-9a-f]{32}");
			assertThat(LogLines.field(line, "spanId")).matches("[0-9a-f]{16}");
		});

		String loggedTraceId = LogLines.field(lines.getFirst(), "traceId");
		List<SpanData> exported = this.spans.byTraceId(loggedTraceId);
		assertThat(exported).isNotEmpty();
	}

}

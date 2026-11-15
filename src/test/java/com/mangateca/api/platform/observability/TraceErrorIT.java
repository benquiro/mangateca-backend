package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.platform.observability.TracingTestSupport.SpanInspector;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/** FR-027 / US3-4: un 500 en GlobalExceptionHandler marca error con tipo de excepción y sin detalle ni pila. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "management.tracing.sampling.probability=1.0")
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class })
class TraceErrorIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private SpanInspector spans;

	@BeforeEach
	void resetSpans() {
		this.spans.reset();
	}

	@Test
	@DisplayName("FR-027: un 500 marca el paso raíz ERROR con exception.type y sin mensaje ni traza de pila")
	void shouldMarkServerSpanErrorWithoutMessageOrStackTrace() {
		String token = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), "probe-trace@example.com");
		EntityExchangeResult<String> result = this.client.get()
			.uri("/api/v1/probes/failure")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(500);

		List<SpanData> serverSpans = this.spans.byAttribute("uri", "/api/v1/probes/failure");
		assertThat(serverSpans).isNotEmpty();
		SpanData root = serverSpans.getFirst();

		assertThat(root.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
		assertThat(SpanInspector.attr(root, "exception.type")).isEqualTo(IllegalStateException.class.getName());
		assertThat(root.getStatus().getDescription()).doesNotContain("detalle interno").doesNotContain("SELECT");

		for (EventData event : root.getEvents()) {
			assertThat(event.getAttributes().asMap().toString())
				.doesNotContain("exception.stacktrace")
				.doesNotContain("detalle interno")
				.doesNotContain("SELECT");
			assertThat(event.getName()).isNotEqualTo("exception");
		}
		assertThat(root.getAttributes().asMap().toString())
			.doesNotContain("detalle interno")
			.doesNotContain("SELECT");
	}

}

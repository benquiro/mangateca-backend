package com.mangateca.api.newsletter;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.mail.support.RecordingMailSender;
import com.mangateca.api.newsletter.support.NewsletterClient;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * US9 / FR-027, constitución V: cuota por IP compartida por las tres rutas anónimas, listado solo para ADMIN y sin PII
 * en los registros. Clase propia: agotar la cuota dejaría sin ella a las demás pruebas del contexto.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "mangateca.rate-limit.newsletter-requests-per-hour=5")
@ExtendWith(OutputCaptureExtension.class)
class NewsletterSecurityIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private RecordingMailSender mailSender;

	private NewsletterClient newsletter;

	@BeforeEach
	void setUp() {
		this.newsletter = new NewsletterClient(this.restClient);
		this.mailSender.clear();
		this.jdbc.sql("DELETE FROM newsletter_subscriptions").update();
	}

	@Test
	@DisplayName("escenario 5: la 6.ª petición en una hora desde la misma IP ⇒ 429 con Retry-After; las tres rutas comparten la cuota")
	void theSixthRequestFromTheSameAddressIsRateLimited(CapturedOutput output) {
		String secret = "privado-" + UUID.randomUUID().toString().substring(0, 8) + "@newsletter.example";

		assertThat(this.newsletter.subscribe(secret).getStatus().value()).isEqualTo(202);
		assertThat(this.newsletter.subscribe("otro-" + secret).getStatus().value()).isEqualTo(202);
		assertThat(this.newsletter.confirm("x".repeat(43)).getStatus().value()).isEqualTo(404);
		assertThat(this.newsletter.unsubscribe("y".repeat(43)).getStatus().value()).isEqualTo(204);
		assertThat(this.newsletter.subscribe("tercero-" + secret).getStatus().value()).isEqualTo(202);

		EntityExchangeResult<String> limited = this.newsletter.subscribe("cuarto-" + secret);

		assertThat(limited.getStatus().value()).isEqualTo(429);
		assertThat(limited.getResponseHeaders().getFirst("Retry-After")).isNotNull();
		assertThat(this.newsletter.confirm("z".repeat(43)).getStatus().value()).isEqualTo(429);
		assertThat(this.newsletter.unsubscribe("z".repeat(43)).getStatus().value()).isEqualTo(429);
		assertThat(output.getAll()).doesNotContain(secret).doesNotContain("x".repeat(43));
	}

	@Test
	@DisplayName("GET /admin/newsletter-subscriptions, /summary y /export sin token ⇒ 401; con rol CUSTOMER ⇒ 403; con ADMIN ⇒ 200")
	void adminListRequiresTheAdminRole() {
		String customer = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
		String summaryUri = NewsletterClient.ADMIN_URI + "/summary";
		String exportUri = NewsletterClient.ADMIN_URI + "/export";

		assertProblemDetails(this.newsletter.list(null, ""), 401, NewsletterClient.ADMIN_URI);
		assertProblemDetails(this.newsletter.summary(null), 401, summaryUri);
		assertProblemDetails(this.newsletter.export(null), 401, exportUri);
		assertProblemDetails(this.newsletter.list(customer, ""), 403, NewsletterClient.ADMIN_URI);
		assertProblemDetails(this.newsletter.summary(customer), 403, summaryUri);
		assertProblemDetails(this.newsletter.export(customer), 403, exportUri);
		assertThat(this.newsletter.list(admin, "").getStatus().value()).isEqualTo(200);
		assertThat(this.newsletter.summary(admin).getStatus().value()).isEqualTo(200);
		assertThat(this.newsletter.export(admin).getStatus().value()).isEqualTo(200);
	}

}

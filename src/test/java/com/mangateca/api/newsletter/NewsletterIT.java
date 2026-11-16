package com.mangateca.api.newsletter;

import static com.mangateca.api.cart.support.CartClient.json;
import static com.mangateca.api.newsletter.support.NewsletterClient.confirmationToken;
import static com.mangateca.api.newsletter.support.NewsletterClient.unsubscribeToken;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.mail.support.RecordingMailSender;
import com.mangateca.api.newsletter.application.NewsletterService;
import com.mangateca.api.newsletter.support.NewsletterClient;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * US9 / FR-021–FR-023, FR-028, FR-028a: doble confirmación, respuesta idéntica, baja idempotente, reenvíos limitados,
 * limpieza de pendientes y listado de administración. Reloj y correo son las fronteras simuladas (research R16).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class NewsletterIT {

	private static final Instant START = Instant.parse("2026-11-16T12:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private RecordingMailSender mailSender;

	@Autowired
	private MutableClock clock;

	@Autowired
	private NewsletterService service;

	@Autowired
	private TestTokens tokens;

	private NewsletterClient newsletter;

	@BeforeEach
	void setUp() {
		this.newsletter = new NewsletterClient(this.restClient);
		this.mailSender.clear();
		this.clock.set(START);
		this.jdbc.sql("DELETE FROM newsletter_subscriptions").update();
	}

	private static String email() {
		return "lector-" + UUID.randomUUID().toString().substring(0, 8) + "@newsletter.example";
	}

	private MimeMessage awaitConfirmationEmailTo(String recipient) {
		Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> !this.mailSender.messagesTo(recipient).isEmpty());
		return this.mailSender.messagesTo(recipient).getLast();
	}

	/** Espera a que un envío posterior llegue: los anteriores, si los hubo, ya se entregaron. */
	private void settleMail() {
		String sentinel = email();
		this.newsletter.subscribe(sentinel);
		awaitConfirmationEmailTo(sentinel);
	}

	private String status(String email) {
		return this.jdbc.sql("SELECT status FROM newsletter_subscriptions WHERE email = ?")
			.param(email)
			.query(String.class)
			.optional()
			.orElse("ABSENT");
	}

	@Test
	@DisplayName("escenarios 1 y 2: la suscripción responde 202 sin cuerpo, envía un correo con los enlaces y la confirmación da 204")
	void subscribeSendsTheEmailAndTheLinkConfirms() throws MessagingException {
		String email = email();

		EntityExchangeResult<String> response = this.newsletter.subscribe(email.toUpperCase());
		MimeMessage message = awaitConfirmationEmailTo(email);

		assertThat(response.getStatus().value()).isEqualTo(202);
		assertThat(response.getResponseBody()).isNullOrEmpty();
		assertThat(status(email)).isEqualTo("PENDING");
		assertThat(message.getSubject()).isNotBlank();
		assertThat(RecordingMailSender.text(message)).contains("/newsletter/confirm#token=")
			.contains("/newsletter/unsubscribe#token=");
		assertThat(RecordingMailSender.html(message)).contains("/newsletter/confirm#token=");

		EntityExchangeResult<String> confirmed = this.newsletter.confirm(confirmationToken(message));

		assertThat(confirmed.getStatus().value()).isEqualTo(204);
		assertThat(status(email)).isEqualTo("CONFIRMED");
		assertThat(this.newsletter.confirm(confirmationToken(message)).getStatus().value())
			.as("la credencial de confirmación es de un solo uso")
			.isEqualTo(404);
	}

	@Test
	@DisplayName("escenario 3: un correo ya confirmado recibe la misma respuesta, sin duplicar la fila ni enviar otro correo")
	void aConfirmedEmailGetsTheSameResponseAndNoDuplicate() {
		String email = email();
		this.newsletter.subscribe(email);
		this.newsletter.confirm(confirmationToken(awaitConfirmationEmailTo(email)));

		EntityExchangeResult<String> again = this.newsletter.subscribe(email);
		settleMail();

		assertThat(again.getStatus().value()).isEqualTo(202);
		assertThat(again.getResponseBody()).isNullOrEmpty();
		assertThat(this.mailSender.messagesTo(email)).hasSize(1);
		assertThat(this.jdbc.sql("SELECT count(*) FROM newsletter_subscriptions WHERE email = ?")
			.param(email)
			.query(Long.class)
			.single()).isEqualTo(1L);
		assertThat(status(email)).isEqualTo("CONFIRMED");
	}

	@Test
	@DisplayName("reenviar a un correo pendiente emite credenciales nuevas: la anterior deja de valer")
	void resubscribingAPendingEmailInvalidatesThePreviousLink() {
		String email = email();
		this.newsletter.subscribe(email);
		String first = confirmationToken(awaitConfirmationEmailTo(email));

		this.newsletter.subscribe(email);
		Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> this.mailSender.messagesTo(email).size() == 2);
		String second = confirmationToken(this.mailSender.messagesTo(email).getLast());

		assertThat(second).isNotEqualTo(first);
		assertThat(this.newsletter.confirm(first).getStatus().value()).isEqualTo(404);
		assertThat(this.newsletter.confirm(second).getStatus().value()).isEqualTo(204);
	}

	@Test
	@DisplayName("escenario 4: la baja responde 204 siempre, borra el correo y las credenciales, y repetirla no cambia nada")
	void unsubscribeIsIdempotentAndErasesTheEmail() {
		String email = email();
		this.newsletter.subscribe(email);
		MimeMessage message = awaitConfirmationEmailTo(email);
		this.newsletter.confirm(confirmationToken(message));
		String unsubscribe = unsubscribeToken(message);

		assertThat(this.newsletter.unsubscribe(unsubscribe).getStatus().value()).isEqualTo(204);
		assertThat(this.newsletter.unsubscribe(unsubscribe).getStatus().value()).isEqualTo(204);
		assertThat(this.newsletter.unsubscribe("credencial-que-no-existe").getStatus().value()).isEqualTo(204);

		assertThat(status(email)).isEqualTo("ABSENT");
		Map<String, Object> row = this.jdbc
			.sql("SELECT status, email, confirmation_token_hash, unsubscribe_token_hash, unsubscribed_at "
					+ "FROM newsletter_subscriptions WHERE status = 'UNSUBSCRIBED'")
			.query()
			.singleRow();
		assertThat(row.get("email")).isNull();
		assertThat(row.get("confirmation_token_hash")).isNull();
		assertThat(row.get("unsubscribe_token_hash")).isNull();
		assertThat(row.get("unsubscribed_at")).isNotNull();
		assertThat(this.newsletter.confirm(confirmationToken(message)).getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("escenario 6: un enlace pendiente de 8 días da 404 genérico `newsletter-link-invalid` y borra la fila")
	void anExpiredPendingLinkIsInvalidAndTheRowIsDeleted() {
		String email = email();
		this.newsletter.subscribe(email);
		String token = confirmationToken(awaitConfirmationEmailTo(email));
		this.clock.advance(Duration.ofDays(8));

		EntityExchangeResult<String> result = this.newsletter.confirm(token);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:newsletter-link-invalid");
		assertThat(json(result).path("instance").asString()).isEqualTo(NewsletterClient.CONFIRM_URI);
		assertThat(status(email)).isEqualTo("ABSENT");
		assertThat(this.jdbc.sql("SELECT count(*) FROM newsletter_subscriptions").query(Long.class).single())
			.isZero();
	}

	@Test
	@DisplayName("un enlace de 7 días exactos todavía confirma")
	void aLinkOfExactlySevenDaysStillConfirms() {
		String email = email();
		this.newsletter.subscribe(email);
		String token = confirmationToken(awaitConfirmationEmailTo(email));
		this.clock.advance(Duration.ofDays(7));

		assertThat(this.newsletter.confirm(token).getStatus().value()).isEqualTo(204);
	}

	@Test
	@DisplayName("reenvíos limitados a 3 por día y por correo: el cuarto intento responde 202 y se descarta en silencio")
	void confirmationEmailsAreLimitedToThreePerDayPerAddress() {
		String email = email();

		for (int i = 0; i < 4; i++) {
			assertThat(this.newsletter.subscribe(email).getStatus().value()).isEqualTo(202);
		}
		settleMail();

		assertThat(this.mailSender.messagesTo(email)).hasSize(3);
		assertThat(status(email)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("la limpieza diaria borra los PENDING de más de 7 días y conserva los vigentes y los confirmados")
	void cleanupDeletesOnlyExpiredPendingSubscriptions() {
		String old = email();
		String confirmed = email();
		this.newsletter.subscribe(old);
		this.newsletter.subscribe(confirmed);
		this.newsletter.confirm(confirmationToken(awaitConfirmationEmailTo(confirmed)));
		this.clock.advance(Duration.ofDays(8));
		String fresh = email();
		this.newsletter.subscribe(fresh);

		int deleted = this.service.purgeExpiredPending();

		assertThat(deleted).isEqualTo(1);
		assertThat(status(old)).isEqualTo("ABSENT");
		assertThat(status(confirmed)).isEqualTo("CONFIRMED");
		assertThat(status(fresh)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("el listado de administración expone status, createdAt y unsubscribedAt, filtra por status y q, y entrega /summary y /export CSV")
	void adminListShowsOnlyConfirmedNewestFirst() {
		// Alta y baja antiguas (> 30 días): no deben contar en las métricas de los últimos 30 días
		String oldActive = "antiguo-" + email();
		this.newsletter.subscribe(oldActive);
		this.newsletter.confirm(confirmationToken(awaitConfirmationEmailTo(oldActive)));
		String oldUnsub = "baja-antigua-" + email();
		this.newsletter.subscribe(oldUnsub);
		MimeMessage oldUnsubMsg = awaitConfirmationEmailTo(oldUnsub);
		this.newsletter.confirm(confirmationToken(oldUnsubMsg));
		this.newsletter.unsubscribe(unsubscribeToken(oldUnsubMsg));

		this.clock.advance(Duration.ofDays(35));

		String first = "uno-" + email();
		String second = "dos-" + email();
		String third = "tres-" + email();
		String pending = "pend-" + email();
		String recentUnsub = "baja-reciente-" + email();
		for (String email : List.of(first, second, third)) {
			this.newsletter.subscribe(email);
			this.newsletter.confirm(confirmationToken(awaitConfirmationEmailTo(email)));
			this.clock.advance(Duration.ofMinutes(5));
		}
		this.newsletter.subscribe(pending);
		this.newsletter.subscribe(recentUnsub);
		MimeMessage recentUnsubMsg = awaitConfirmationEmailTo(recentUnsub);
		this.newsletter.confirm(confirmationToken(recentUnsubMsg));
		this.clock.advance(Duration.ofMinutes(1));
		this.newsletter.unsubscribe(unsubscribeToken(recentUnsubMsg));

		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));

		EntityExchangeResult<String> page = this.newsletter.list(admin, "?status=ACTIVE&size=2");
		EntityExchangeResult<String> rest = this.newsletter.list(admin, "?status=ACTIVE&size=2&page=1");
		EntityExchangeResult<String> all = this.newsletter.list(admin, "?size=20");
		EntityExchangeResult<String> unsubscribed = this.newsletter.list(admin, "?status=UNSUBSCRIBED");
		EntityExchangeResult<String> byQuery = this.newsletter.list(admin, "?q=DOS-");

		assertThat(page.getStatus().value()).isEqualTo(200);
		JsonNode content = json(page).path("content");
		assertThat(content).hasSize(2);
		assertThat(content.get(0).path("email").asString()).isEqualTo(third);
		assertThat(content.get(0).path("status").asString()).isEqualTo("ACTIVE");
		assertThat(content.get(0).path("createdAt").asString()).isNotBlank();
		assertThat(content.get(0).path("unsubscribedAt").isNull()).isTrue();
		assertThat(content.get(1).path("email").asString()).isEqualTo(second);
		assertThat(content.get(0).path("id").asString()).isNotBlank();
		assertThat(content.get(0).path("confirmedAt").asString()).isNotBlank();
		assertThat(json(page).path("page").path("totalElements").asLong()).isEqualTo(4L);
		assertThat(json(rest).path("content")).hasSize(2);
		assertThat(json(rest).path("content").get(0).path("email").asString()).isEqualTo(first);
		assertThat(json(rest).path("content").get(1).path("email").asString()).isEqualTo(oldActive);
		assertThat(page.getResponseBody()).doesNotContain(pending);

		assertThat(json(all).path("page").path("totalElements").asLong()).isEqualTo(7L);
		assertThat(json(unsubscribed).path("content")).hasSize(2);
		assertThat(json(unsubscribed).path("content").get(0).path("status").asString()).isEqualTo("UNSUBSCRIBED");
		assertThat(json(unsubscribed).path("content").get(0).path("email").isNull()).isTrue();
		assertThat(json(unsubscribed).path("content").get(0).path("unsubscribedAt").isNull()).isFalse();
		assertThat(json(byQuery).path("content")).hasSize(1);
		assertThat(json(byQuery).path("content").get(0).path("email").asString()).isEqualTo(second);
		assertThat(this.newsletter.list(admin, "?status=BOGUS").getStatus().value()).isEqualTo(400);

		EntityExchangeResult<String> summaryRes = this.newsletter.summary(admin);
		assertThat(summaryRes.getStatus().value()).isEqualTo(200);
		JsonNode summary = json(summaryRes);
		assertThat(summary.path("activeCount").asLong()).isEqualTo(4L);
		assertThat(summary.path("signupsLast30Days").asLong()).isEqualTo(4L);
		assertThat(summary.path("unsubscribesLast30Days").asLong()).isEqualTo(1L);

		EntityExchangeResult<String> csvRes = this.newsletter.export(admin);
		assertThat(csvRes.getStatus().value()).isEqualTo(200);
		assertThat(csvRes.getResponseHeaders().getContentType().toString()).contains("text/csv");
		assertThat(csvRes.getResponseHeaders().getFirst("Content-Disposition"))
			.contains("newsletter-subscriptions.csv");
		String csv = csvRes.getResponseBody();
		assertThat(csv).startsWith("email,confirmedAt,createdAt\r\n");
		assertThat(csv).contains(third).contains(second).contains(first).contains(oldActive);
		assertThat(csv).doesNotContain(pending);
	}

	@Test
	@DisplayName("un correo mal formado o ausente ⇒ 400 y no se crea ninguna fila")
	void aMalformedEmailIsRejected() {
		assertThat(this.newsletter.subscribe("no-es-un-correo").getStatus().value()).isEqualTo(400);
		assertThat(this.newsletter.subscribe("usuario@localhost").getStatus().value()).as("dominio sin punto")
			.isEqualTo(400);
		assertThat(this.newsletter.post(NewsletterClient.SUBSCRIBE_URI, "{}").getStatus().value()).isEqualTo(400);
		assertThat(this.jdbc.sql("SELECT count(*) FROM newsletter_subscriptions").query(Long.class).single())
			.isZero();
	}

}

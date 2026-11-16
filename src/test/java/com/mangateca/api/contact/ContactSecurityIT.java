package com.mangateca.api.contact;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.contact.support.ContactClient;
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
 * US10 / FR-027, constitución V: cuota por IP, rutas de administración solo para ADMIN y sin PII en los registros.
 * Clase propia: agotar la cuota dejaría sin ella a las demás pruebas del contexto.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "mangateca.rate-limit.contact-requests-per-hour=5")
@ExtendWith(OutputCaptureExtension.class)
class ContactSecurityIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private ContactClient contact;

	@BeforeEach
	void setUp() {
		this.contact = new ContactClient(this.restClient);
		this.jdbc.sql("DELETE FROM contact_messages").update();
	}

	@Test
	@DisplayName("escenario 4: el 6.º envío en una hora desde la misma IP ⇒ 429 con Retry-After, sin nombre, correo ni texto en los registros")
	void theSixthSubmissionFromTheSameAddressIsRateLimited(CapturedOutput output) {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		String name = "Privada-" + suffix;
		String email = "privado-" + suffix + "@contacto.example";
		String message = "Texto-confidencial-" + suffix;

		for (int i = 0; i < 4; i++) {
			assertThat(this.contact.send(name, email, "Duda " + i, message).getStatus().value()).isEqualTo(201);
		}
		assertThat(this.contact.send(name, "no-es-un-correo-" + suffix, "Duda", message).getStatus().value())
			.as("un envío inválido también cuenta para la cuota y no registra el valor rechazado")
			.isEqualTo(400);
		EntityExchangeResult<String> limited = this.contact.send(name, email, "Duda 6", message);

		assertThat(limited.getStatus().value()).isEqualTo(429);
		assertThat(limited.getResponseHeaders().getFirst("Retry-After")).isNotNull();
		assertThat(this.jdbc.sql("SELECT count(*) FROM contact_messages").query(Long.class).single()).isEqualTo(4L);
		assertThat(output.getAll()).doesNotContain("no-es-un-correo-" + suffix);
		assertThat(output.getAll()).doesNotContain(name).doesNotContain(email).doesNotContain(message);
	}

	@Test
	@DisplayName("las tres rutas de administración sin token ⇒ 401, con rol CUSTOMER ⇒ 403 y con ADMIN ⇒ 200")
	void adminRoutesRequireTheAdminRole() {
		String customer = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
		String id = UUID.randomUUID().toString();
		String detail = ContactClient.ADMIN_URI + "/" + id;
		String status = detail + "/status";

		assertProblemDetails(this.contact.list(null, ""), 401, ContactClient.ADMIN_URI);
		assertProblemDetails(this.contact.get(null, detail), 401, detail);
		assertProblemDetails(this.contact.markHandled(null, id), 401, status);
		assertProblemDetails(this.contact.list(customer, ""), 403, ContactClient.ADMIN_URI);
		assertProblemDetails(this.contact.get(customer, detail), 403, detail);
		assertProblemDetails(this.contact.markHandled(customer, id), 403, status);
		assertThat(this.contact.list(admin, "").getStatus().value()).isEqualTo(200);
	}

}

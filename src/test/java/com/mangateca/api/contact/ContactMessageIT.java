package com.mangateca.api.contact;

import static com.mangateca.api.cart.support.CartClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.contact.application.ContactMessageService;
import com.mangateca.api.contact.support.ContactClient;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
 * US10 / FR-024, FR-028a: envío anónimo, validación por campo, bandeja de administración con filtro y paginación,
 * atención idempotente y retención de 24 meses. El reloj es la única frontera simulada (research R16).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ContactMessageIT {

	private static final Instant START = Instant.parse("2026-11-16T12:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private ContactMessageService service;

	@Autowired
	private TestTokens tokens;

	private ContactClient contact;

	private String admin;

	@BeforeEach
	void setUp() {
		this.contact = new ContactClient(this.restClient);
		this.admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
		this.clock.set(START);
		this.jdbc.sql("DELETE FROM contact_messages").update();
	}

	private EntityExchangeResult<String> sendValid(String subject) {
		return this.contact.send("Lectora Anónima", "lectora@contacto.example", subject, "Hola, tengo una duda.");
	}

	private static Instant monthsBefore(Instant now, int months) {
		return now.atZone(ZoneOffset.UTC).minusMonths(months).toInstant();
	}

	private long count() {
		return this.jdbc.sql("SELECT count(*) FROM contact_messages").query(Long.class).single();
	}

	@Test
	@DisplayName("escenario 1: un mensaje válido responde 201 con {id, status: PENDING, createdAt} y no reenvía los datos")
	void aValidMessageIsRegisteredAsPending() {
		EntityExchangeResult<String> response = this.contact.send("  Lectora Anónima ", "Lectora@Contacto.Example",
				"Pedido 1042", "Mi pedido llegó con la cubierta doblada.");

		JsonNode body = json(response);
		assertThat(response.getStatus().value()).isEqualTo(201);
		assertThat(body.propertyNames()).containsExactlyInAnyOrder("id", "status", "createdAt");
		assertThat(body.path("status").asString()).isEqualTo("PENDING");
		assertThat(Instant.parse(body.path("createdAt").asString())).isEqualTo(START);
		assertThat(response.getResponseBody()).doesNotContain("Lectora").doesNotContain("cubierta");
		assertThat(this.jdbc.sql("SELECT status, name, subject FROM contact_messages WHERE id = ?")
			.param(UUID.fromString(body.path("id").asString()))
			.query((rs, row) -> List.of(rs.getString("status"), rs.getString("name"), rs.getString("subject")))
			.single()).containsExactly("PENDING", "Lectora Anónima", "Pedido 1042");
	}

	@Test
	@DisplayName("escenario 2: mensaje vacío, correo mal formado o campos fuera de rango ⇒ 400 por campo y ninguna fila; 5.000 caracteres aún entran")
	void invalidInputIsRejectedPerField() {
		EntityExchangeResult<String> blank = this.contact.send("Ana", "ana@contacto.example", "Duda", "   ");
		EntityExchangeResult<String> badEmail = this.contact.send("Ana", "no-es-un-correo", "Duda", "Hola");
		EntityExchangeResult<String> noDot = this.contact.send("Ana", "ana@localhost", "Duda", "Hola");
		EntityExchangeResult<String> tooLong = this.contact.send("Ana", "ana@contacto.example", "Duda",
				"x".repeat(5001));
		EntityExchangeResult<String> longName = this.contact.send("n".repeat(101), "ana@contacto.example", "Duda",
				"Hola");
		EntityExchangeResult<String> noSubject = this.contact.send("Ana", "ana@contacto.example", " ", "Hola");
		EntityExchangeResult<String> empty = this.contact.post(ContactClient.SEND_URI, "{}");

		assertThat(blank.getStatus().value()).isEqualTo(400);
		assertThat(fields(blank)).containsExactly("message");
		assertThat(fields(badEmail)).containsExactly("email");
		assertThat(fields(noDot)).containsExactly("email");
		assertThat(fields(tooLong)).containsExactly("message");
		assertThat(fields(longName)).containsExactly("name");
		assertThat(fields(noSubject)).containsExactly("subject");
		assertThat(fields(empty)).containsExactlyInAnyOrder("name", "email", "subject", "message");
		assertThat(count()).isZero();

		EntityExchangeResult<String> limit = this.contact.send("Ana", "ana@contacto.example", "Duda", "x".repeat(5000));

		assertThat(limit.getStatus().value()).isEqualTo(201);
		assertThat(count()).isEqualTo(1);
	}

	private static List<String> fields(EntityExchangeResult<String> response) {
		assertThat(response.getStatus().value()).isEqualTo(400);
		List<String> fields = new ArrayList<>();
		json(response).path("errors").forEach(error -> fields.add(error.path("field").asString()));
		return fields.stream().distinct().toList();
	}

	@Test
	@DisplayName("escenario 3: el listado va paginado por createdAt descendente y id, filtra por status y no incluye el cuerpo del mensaje")
	void adminListIsPagedFilteredAndOrdered() {
		List<String> ids = new ArrayList<>();
		for (String subject : List.of("Primero", "Segundo", "Tercero")) {
			ids.add(json(sendValid(subject)).path("id").asString());
			this.clock.advance(Duration.ofMinutes(5));
		}
		this.contact.markHandled(this.admin, ids.get(0));

		EntityExchangeResult<String> page = this.contact.list(this.admin, "?size=2");
		EntityExchangeResult<String> rest = this.contact.list(this.admin, "?size=2&page=1");
		EntityExchangeResult<String> pending = this.contact.list(this.admin, "?status=PENDING");
		EntityExchangeResult<String> handled = this.contact.list(this.admin, "?status=HANDLED");

		assertThat(page.getStatus().value()).isEqualTo(200);
		JsonNode content = json(page).path("content");
		assertThat(content).hasSize(2);
		assertThat(content.get(0).path("subject").asString()).isEqualTo("Tercero");
		assertThat(content.get(1).path("subject").asString()).isEqualTo("Segundo");
		assertThat(content.get(0).path("id").asString()).isEqualTo(ids.get(2));
		assertThat(content.get(0).has("message")).as("el listado no trae el cuerpo").isFalse();
		assertThat(json(page).path("page").path("totalElements").asLong()).isEqualTo(3L);
		assertThat(json(rest).path("content")).hasSize(1);
		assertThat(json(rest).path("content").get(0).path("subject").asString()).isEqualTo("Primero");
		assertThat(json(pending).path("content")).hasSize(2);
		assertThat(json(handled).path("content")).hasSize(1);
		assertThat(json(handled).path("content").get(0).path("id").asString()).isEqualTo(ids.get(0));
		assertThat(this.contact.list(this.admin, "?size=101").getStatus().value()).isEqualTo(400);
		assertThat(this.contact.list(this.admin, "?status=OTHER").getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("escenario 3: el detalle trae el mensaje completo y PENDING → HANDLED es idempotente: el segundo PUT no cambia handledAt")
	void markHandledIsIdempotent() {
		String id = json(this.contact.send("Ana", "ana@contacto.example", "Duda", "Texto completo del mensaje.")).path("id")
			.asString();

		JsonNode detail = json(this.contact.get(this.admin, ContactClient.ADMIN_URI + "/" + id));
		assertThat(detail.path("message").asString()).isEqualTo("Texto completo del mensaje.");
		assertThat(detail.path("name").asString()).isEqualTo("Ana");
		assertThat(detail.path("email").asString()).isEqualTo("ana@contacto.example");
		assertThat(detail.path("status").asString()).isEqualTo("PENDING");
		assertThat(detail.path("handledAt").isNull()).isTrue();

		this.clock.advance(Duration.ofHours(1));
		EntityExchangeResult<String> first = this.contact.markHandled(this.admin, id);
		this.clock.advance(Duration.ofHours(1));
		EntityExchangeResult<String> second = this.contact.markHandled(this.admin, id);

		assertThat(first.getStatus().value()).isEqualTo(200);
		assertThat(json(first).path("status").asString()).isEqualTo("HANDLED");
		assertThat(Instant.parse(json(first).path("handledAt").asString())).isEqualTo(START.plus(Duration.ofHours(1)));
		assertThat(second.getStatus().value()).isEqualTo(200);
		assertThat(json(second).path("handledAt").asString()).isEqualTo(json(first).path("handledAt").asString());
	}

	@Test
	@DisplayName("un identificador inexistente ⇒ 404 en el detalle y en el cambio de estado; un estado distinto de HANDLED ⇒ 400")
	void unknownMessagesAndInvalidStatusesAreRejected() {
		String id = json(sendValid("Duda")).path("id").asString();
		String unknown = UUID.randomUUID().toString();

		assertThat(this.contact.get(this.admin, ContactClient.ADMIN_URI + "/" + unknown).getStatus().value())
			.isEqualTo(404);
		assertThat(this.contact.markHandled(this.admin, unknown).getStatus().value()).isEqualTo(404);
		assertThat(this.contact.updateStatus(this.admin, id, "{\"status\":\"PENDING\"}").getStatus().value())
			.isEqualTo(400);
		assertThat(this.contact.updateStatus(this.admin, id, "{}").getStatus().value()).isEqualTo(400);
		assertThat(this.jdbc.sql("SELECT status FROM contact_messages WHERE id = ?")
			.param(UUID.fromString(id))
			.query(String.class)
			.single()).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("la limpieza diaria borra los mensajes de 25 meses y conserva los de 23, atendidos o no")
	void retentionDeletesOnlyMessagesOlderThanTwentyFourMonths() {
		this.clock.set(monthsBefore(START, 25));
		String old = json(sendValid("Antiguo")).path("id").asString();
		this.contact.markHandled(this.admin, old);
		String oldPending = json(sendValid("Antiguo pendiente")).path("id").asString();
		this.clock.set(monthsBefore(START, 23));
		String recent = json(sendValid("Reciente")).path("id").asString();
		this.clock.set(START);

		int deleted = this.service.purgeExpired();

		assertThat(deleted).isEqualTo(2);
		assertThat(this.jdbc.sql("SELECT id FROM contact_messages").query(UUID.class).list())
			.containsExactly(UUID.fromString(recent))
			.doesNotContain(UUID.fromString(old), UUID.fromString(oldPending));
	}

}

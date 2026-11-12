package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.ProblemDetailsAssertions;
import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.audit.domain.AdminAuditEntryRepository;
import com.mangateca.api.audit.support.AuditTestClient;
import com.mangateca.api.audit.support.AuditTestData;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;

/** US4: solo los administradores leen la auditoría, no hay operación de escritura y los logs no filtran contenido. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ExtendWith(OutputCaptureExtension.class)
class AdminAuditSecurityIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Test
	@DisplayName("US4-3: sin token → 401 y con token CUSTOMER → 403, ambos ProblemDetail")
	void onlyAdministratorsCanRead() {
		AuditTestClient audit = new AuditTestClient(this.client);
		String customer = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), "c@example.com");

		EntityExchangeResult<String> anonymous = audit.list(null, "");
		EntityExchangeResult<String> forbidden = audit.list(customer, "");

		ProblemDetailsAssertions.assertProblemDetails(anonymous, 401, AuditTestClient.PATH);
		ProblemDetailsAssertions.assertProblemDetails(forbidden, 403, AuditTestClient.PATH);
	}

	@ParameterizedTest(name = "{0}: colección → 405, entrada por id → 404")
	@ValueSource(strings = { "POST", "PUT", "PATCH", "DELETE" })
	@DisplayName("US4-1: no existe ninguna operación de escritura y la entrada existente no cambia")
	void thereIsNoWriteOperation(String method) {
		UUID actor = UUID.randomUUID();
		UUID resource = UUID.randomUUID();
		AuditTestData data = new AuditTestData(this.jdbc);
		data.insert("PRODUCT_PRICE", actor, "w@mangateca.com", "PRODUCT", resource, "1 CLP", "2 CLP", null, null,
				null, Instant.parse("2026-03-01T10:00:00Z"));
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "adm@mangateca.com");
		AuditTestClient audit = new AuditTestClient(this.client);
		JsonNode before = audit.listOk(admin, "actorId=" + actor);
		UUID entryId = UUID.fromString(before.path("content").get(0).path("id").asString());

		EntityExchangeResult<String> onCollection = send(method, AuditTestClient.PATH, admin);
		EntityExchangeResult<String> onEntry = send(method, AuditTestClient.PATH + "/" + entryId, admin);

		ProblemDetailsAssertions.assertProblemDetails(onCollection, 405, AuditTestClient.PATH);
		ProblemDetailsAssertions.assertProblemDetails(onEntry, 404, AuditTestClient.PATH + "/" + entryId);
		assertThat(audit.listOk(admin, "actorId=" + actor)).isEqualTo(before);
		data.deleteByActor(actor);
	}

	@Test
	@DisplayName("FR-009: el repositorio no declara ningún método delete* ni saveAll")
	void repositoryHasNoDeleteOperations() {
		List<String> names = Arrays.stream(AdminAuditEntryRepository.class.getMethods()).map(Method::getName).toList();

		assertThat(names).noneMatch(name -> name.startsWith("delete") || name.equals("saveAll"));
	}

	@Test
	@DisplayName("FR-011: registrar y consultar entradas no deja la nota ni el correo en los logs")
	void logsDoNotContainTheEntryContent(CapturedOutput output) {
		String secretNote = "NOTA-SECRETA-" + UUID.randomUUID();
		String secretEmail = "autor-secreto-" + UUID.randomUUID() + "@mangateca.com";
		UUID adminId = UUID.randomUUID();
		String admin = this.tokens.token(adminId.toString(), List.of("ADMIN"), secretEmail);
		UUID product = CartTestData.publishedProduct(new CatalogTestData(this.jdbc), new InventoryTestData(this.jdbc),
				"P " + UUID.randomUUID(), 1000, 10);
		EntityExchangeResult<String> adjusted = this.client.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"delta\":-1,\"reason\":\"LOSS\",\"note\":\"" + secretNote + "\",\"version\":0}")
			.exchange()
			.returnResult(String.class);
		assertThat(adjusted.getStatus().value()).isEqualTo(201);

		JsonNode entries = new AuditTestClient(this.client).listOk(admin, "actorId=" + adminId);

		assertThat(entries.path("content")).hasSize(1);
		assertThat(entries.path("content").get(0).path("note").asString()).isEqualTo(secretNote);
		assertThat(output.getAll()).doesNotContain(secretNote).doesNotContain(secretEmail);
	}

	private EntityExchangeResult<String> send(String method, String uri, String token) {
		return this.client.method(HttpMethod.valueOf(method))
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{}")
			.exchange()
			.returnResult(String.class);
	}

}

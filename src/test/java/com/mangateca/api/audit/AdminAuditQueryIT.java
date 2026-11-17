package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.audit.support.AuditTestClient;
import com.mangateca.api.audit.support.AuditTestData;
import tools.jackson.databind.JsonNode;

/** US3: la consulta filtra, ordena y pagina. Cada test usa actores y recursos aleatorios propios. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminAuditQueryIT {

	private static final Instant DAY1 = Instant.parse("2026-03-01T10:00:00Z");

	private static final Instant DAY2 = Instant.parse("2026-03-02T10:00:00Z");

	private static final Instant DAY3 = Instant.parse("2026-03-03T10:00:00Z");

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private AuditTestClient audit;

	private AuditTestData data;

	private final UUID actorA = UUID.randomUUID();

	private final UUID actorB = UUID.randomUUID();

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.audit = new AuditTestClient(this.client);
		this.data = new AuditTestData(this.jdbc);
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "lector@mangateca.example");
	}

	@Test
	@DisplayName("US3-4: actorId + rango devuelve solo lo del autor dentro del rango, de lo más reciente a lo más antiguo")
	void filtersByActorAndRangeNewestFirst() {
		UUID product = UUID.randomUUID();
		this.data.insert("PRODUCT_PRICE", this.actorA, "a@mangateca.example", "PRODUCT", product, "1 CLP", "2 CLP", null,
				null, null, DAY1);
		this.data.insert("PRODUCT_PRICE", this.actorA, "a@mangateca.example", "PRODUCT", product, "2 CLP", "3 CLP", null,
				null, null, DAY2);
		this.data.insert("PRODUCT_PRICE", this.actorA, "a@mangateca.example", "PRODUCT", product, "3 CLP", "4 CLP", null,
				null, null, DAY3);
		this.data.insert("PRODUCT_PRICE", this.actorB, "b@mangateca.example", "PRODUCT", product, "4 CLP", "5 CLP", null,
				null, null, DAY2);

		// from inclusivo, to exclusivo: DAY1 entra, DAY3 no
		JsonNode page = this.audit.listOk(this.adminToken,
				"actorId=" + this.actorA + "&from=" + DAY1 + "&to=" + DAY3);

		assertThat(newValues(page)).containsExactly("3 CLP", "2 CLP");
		assertThat(page.path("content").get(0).path("actor").path("id").asString()).isEqualTo(this.actorA.toString());
		assertThat(page.path("content").get(0).path("actor").path("email").asString()).isEqualTo("a@mangateca.example");
		assertThat(Instant.parse(page.path("content").get(0).path("occurredAt").asString())).isEqualTo(DAY2);
	}

	@Test
	@DisplayName("Cada filtro por separado y combinados")
	void filtersIndependentlyAndCombined() {
		UUID product = UUID.randomUUID();
		UUID order = UUID.randomUUID();
		this.data.insert("PRODUCT_PRICE", this.actorA, "a@mangateca.example", "PRODUCT", product, "1 CLP", "2 CLP", null,
				null, null, DAY1);
		this.data.insert("STOCK_ADJUSTMENT", this.actorB, "b@mangateca.example", "PRODUCT", product, "3", "1", "LOSS",
				"merma", null, DAY2);
		this.data.insert("ORDER_STATUS", this.actorB, "b@mangateca.example", "ORDER", order, "PAID", "SHIPPED", null,
				"enviado", null, DAY3);

		assertThat(newValues(this.audit.listOk(this.adminToken, "resourceType=PRODUCT&resourceId=" + product)))
			.containsExactly("1", "2 CLP");
		assertThat(newValues(this.audit.listOk(this.adminToken, "actorId=" + this.actorB)))
			.containsExactly("SHIPPED", "1");
		assertThat(newValues(this.audit.listOk(this.adminToken,
				"actorId=" + this.actorB + "&changeType=STOCK_ADJUSTMENT")))
			.containsExactly("1");
		assertThat(newValues(this.audit.listOk(this.adminToken,
				"resourceType=PRODUCT&resourceId=" + product + "&changeType=PRODUCT_PRICE")))
			.containsExactly("2 CLP");

		JsonNode stock = this.audit.listOk(this.adminToken, "actorId=" + this.actorB + "&changeType=STOCK_ADJUSTMENT")
			.path("content")
			.get(0);
		assertThat(stock.path("resource").path("type").asString()).isEqualTo("PRODUCT");
		assertThat(stock.path("resource").has("label")).isTrue();
		assertThat(stock.path("previousValue").asString()).isEqualTo("3");
		assertThat(stock.path("reason").asString()).isEqualTo("LOSS");
		assertThat(stock.path("note").asString()).isEqualTo("merma");
		assertThat(stock.path("refundReference").isNull()).isTrue();

		JsonNode orderAudit = this.audit.listOk(this.adminToken, "actorId=" + this.actorB + "&changeType=ORDER_STATUS")
			.path("content")
			.get(0);
		assertThat(orderAudit.path("resource").path("type").asString()).isEqualTo("ORDER");
		assertThat(orderAudit.path("resource").path("label").asString())
			.isEqualTo("#" + order.toString().substring(0, 8).toUpperCase());
	}

	@Test
	@DisplayName("A igual instante, el orden es por id descendente")
	void ordersByIdDescendingOnTies() {
		UUID product = UUID.randomUUID();
		for (int i = 0; i < 4; i++) {
			this.data.insert("PRODUCT_PRICE", this.actorA, "a@mangateca.example", "PRODUCT", product, i + "0 CLP",
					i + "1 CLP", null, null, null, DAY1);
		}

		JsonNode page = this.audit.listOk(this.adminToken, "actorId=" + this.actorA);

		List<String> ids = new ArrayList<>();
		page.path("content").forEach(entry -> ids.add(entry.path("id").asString()));
		assertThat(ids).hasSize(4).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	@DisplayName("US3-5: size=2 pagina con totalElements y totalPages correctos; size=101 → 400")
	void paginates() {
		UUID product = UUID.randomUUID();
		for (int i = 0; i < 5; i++) {
			this.data.insert("PRODUCT_PRICE", this.actorA, "a@mangateca.example", "PRODUCT", product, i + "0 CLP",
					i + "1 CLP", null, null, null, DAY1.plusSeconds(i));
		}

		JsonNode first = this.audit.listOk(this.adminToken, "actorId=" + this.actorA + "&size=2&page=0");
		JsonNode last = this.audit.listOk(this.adminToken, "actorId=" + this.actorA + "&size=2&page=2");

		assertThat(first.path("content")).hasSize(2);
		assertThat(first.path("page").path("size").asInt()).isEqualTo(2);
		assertThat(first.path("page").path("number").asInt()).isZero();
		assertThat(first.path("page").path("totalElements").asLong()).isEqualTo(5);
		assertThat(first.path("page").path("totalPages").asInt()).isEqualTo(3);
		assertThat(last.path("content")).hasSize(1);
		assertThat(last.path("page").path("number").asInt()).isEqualTo(2);

		EntityExchangeResult<String> tooBig = this.audit.list(this.adminToken, "size=101");
		assertThat(tooBig.getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("FR-014: rango invertido o recurso incompleto → 400 invalid-audit-filter; tipo desconocido → 400")
	void rejectsInvalidFilters() {
		UUID id = UUID.randomUUID();

		assertInvalidFilter("from=" + DAY3 + "&to=" + DAY1);
		assertInvalidFilter("from=" + DAY2 + "&to=" + DAY2);
		assertInvalidFilter("resourceId=" + id);
		assertInvalidFilter("resourceType=PRODUCT");

		assertThat(this.audit.list(this.adminToken, "changeType=FOO").getStatus().value()).isEqualTo(400);
		assertThat(this.audit.list(this.adminToken, "resourceType=FOO&resourceId=" + id).getStatus().value())
			.isEqualTo(400);
	}

	@Test
	@DisplayName("FR-015: recurso inexistente o actor sin entradas → 200 con content vacío")
	void returnsEmptyPageWhenNothingMatches() {
		JsonNode byResource = this.audit.listOk(this.adminToken,
				"resourceType=ACCOUNT&resourceId=" + UUID.randomUUID());
		JsonNode byActor = this.audit.listOk(this.adminToken, "actorId=" + UUID.randomUUID());

		assertThat(byResource.path("content")).isEmpty();
		assertThat(byResource.path("page").path("totalElements").asLong()).isZero();
		assertThat(byActor.path("content")).isEmpty();
	}

	private void assertInvalidFilter(String query) {
		EntityExchangeResult<String> result = this.audit.list(this.adminToken, query);

		assertThat(result.getStatus().value()).as(query).isEqualTo(400);
		JsonNode problem = AuditTestClient.json(result);
		assertThat(problem.path("type").asString()).as(query).isEqualTo("urn:mangateca:problem:invalid-audit-filter");
		assertThat(problem.path("detail").asString()).isEqualTo("El filtro de auditoría no es válido.");
	}

	private static List<String> newValues(JsonNode page) {
		List<String> values = new ArrayList<>();
		page.path("content").forEach(entry -> values.add(entry.path("newValue").asString()));
		return values;
	}

}

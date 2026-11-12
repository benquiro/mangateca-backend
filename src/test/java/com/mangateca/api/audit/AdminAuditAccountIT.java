package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.audit.support.AuditTestClient;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import tools.jackson.databind.JsonNode;

/** US2: cada cambio de rol y cada bloqueo o desbloqueo efectivo deja una entrada con autor, anterior y nuevo. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
class AdminAuditAccountIT {

	private static final String USERS = "/api/v1/admin/users/";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private IdentityTestClient identity;

	private AuditTestClient audit;

	private Session adminA;

	private Session adminB;

	@BeforeEach
	void setUp() {
		this.identity = new IdentityTestClient(this.client, this.userRepository, this.transactionTemplate);
		this.audit = new AuditTestClient(this.client);
		this.adminA = this.identity.registerAdminAndLogin();
		this.adminB = this.identity.registerAdminAndLogin();
	}

	@Test
	@DisplayName("US2-1: promover CUSTOMER → ADMIN deja una entrada ACCOUNT_ROLE con el autor y los roles")
	void roleChangeRecordsAnEntry() {
		Session customer = this.identity.registerAndLogin();

		EntityExchangeResult<String> result = put(customer.userId(), "role", "ADMIN", this.adminA);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode entries = entriesOf(customer.userId());
		assertThat(entries.path("content")).hasSize(1);
		JsonNode entry = entries.path("content").get(0);
		assertThat(entry.path("changeType").asString()).isEqualTo("ACCOUNT_ROLE");
		assertThat(entry.path("resource").path("type").asString()).isEqualTo("ACCOUNT");
		assertThat(entry.path("resource").path("id").asString()).isEqualTo(customer.userId().toString());
		assertThat(entry.path("actor").path("id").asString()).isEqualTo(this.adminA.userId().toString());
		assertThat(entry.path("actor").path("email").asString()).isEqualTo(this.adminA.email());
		assertThat(entry.path("previousValue").asString()).isEqualTo("CUSTOMER");
		assertThat(entry.path("newValue").asString()).isEqualTo("ADMIN");
	}

	@Test
	@DisplayName("US2-2: asignar el mismo rol no deja ninguna entrada")
	void sameRoleRecordsNothing() {
		Session customer = this.identity.registerAndLogin();

		EntityExchangeResult<String> result = put(customer.userId(), "role", "CUSTOMER", this.adminA);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(entriesOf(customer.userId()).path("content")).isEmpty();
	}

	@Test
	@DisplayName("US2-3: bloquear y desbloquear dejan ACCOUNT_STATUS; repetir el estado no deja entrada nueva")
	void statusChangesRecordEntries() {
		Session customer = this.identity.registerAndLogin();

		put(customer.userId(), "status", "BLOCKED", this.adminA);
		put(customer.userId(), "status", "BLOCKED", this.adminA);
		JsonNode afterBlock = entriesOf(customer.userId());
		put(customer.userId(), "status", "ENABLED", this.adminA);
		JsonNode afterUnblock = entriesOf(customer.userId());

		assertThat(afterBlock.path("content")).hasSize(1);
		assertThat(afterBlock.path("content").get(0).path("changeType").asString()).isEqualTo("ACCOUNT_STATUS");
		assertThat(afterBlock.path("content").get(0).path("previousValue").asString()).isEqualTo("ENABLED");
		assertThat(afterBlock.path("content").get(0).path("newValue").asString()).isEqualTo("BLOCKED");
		assertThat(afterUnblock.path("content")).hasSize(2);
		assertThat(afterUnblock.path("content").get(0).path("previousValue").asString()).isEqualTo("BLOCKED");
		assertThat(afterUnblock.path("content").get(0).path("newValue").asString()).isEqualTo("ENABLED");
	}

	@Test
	@DisplayName("Edge Case: las entradas de un autor que pierde su rol conservan su correo original")
	void entriesOfAnAuthorWhoLosesAccessKeepTheirEmail() {
		Session customer = this.identity.registerAndLogin();
		put(customer.userId(), "role", "ADMIN", this.adminA);

		EntityExchangeResult<String> blocked = put(this.adminA.userId(), "status", "BLOCKED", this.adminB);

		assertThat(blocked.getStatus().value()).isEqualTo(200);
		JsonNode entries = entriesOf(customer.userId());
		assertThat(entries.path("content")).hasSize(1);
		assertThat(entries.path("content").get(0).path("actor").path("email").asString())
			.isEqualTo(this.adminA.email());
		JsonNode byAuthor = this.audit.listOk(this.adminB.accessToken(), "actorId=" + this.adminA.userId());
		assertThat(byAuthor.path("content")).hasSize(1);
	}

	@Test
	@DisplayName("Edge Case: el intento sobre la propia cuenta responde 409 self-administration y no deja entrada")
	void selfAdministrationRecordsNothing() {
		EntityExchangeResult<String> result = put(this.adminA.userId(), "role", "CUSTOMER", this.adminA);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(AuditTestClient.json(result).path("type").asString()).endsWith("self-administration");
		assertThat(entriesOf(this.adminA.userId()).path("content")).isEmpty();
	}

	@Test
	@DisplayName("Sin claim email en el token, cambiar rol o estado responde 401 y no deja entrada")
	void missingEmailClaimIsRejected() {
		Session customer = this.identity.registerAndLogin();
		String tokenWithoutEmail = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
		// El mismo token es válido para consultar: el 401 de abajo se debe solo a la falta del correo.
		assertThat(this.audit.list(tokenWithoutEmail, "").getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> role = putWithToken(customer.userId(), "role", "ADMIN", tokenWithoutEmail);
		EntityExchangeResult<String> status = putWithToken(customer.userId(), "status", "BLOCKED", tokenWithoutEmail);

		assertThat(role.getStatus().value()).isEqualTo(401);
		assertThat(status.getStatus().value()).isEqualTo(401);
		assertThat(entriesOf(customer.userId()).path("content")).isEmpty();
	}

	private EntityExchangeResult<String> put(UUID userId, String what, String target, Session by) {
		return putWithToken(userId, what, target, by.accessToken());
	}

	private EntityExchangeResult<String> putWithToken(UUID userId, String what, String target, String token) {
		return this.client.put()
			.uri(USERS + userId + "/" + what)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"" + what + "\":\"" + target + "\"}")
			.exchange()
			.returnResult(String.class);
	}

	private JsonNode entriesOf(UUID accountId) {
		return this.audit.listOk(this.adminB.accessToken(), "resourceType=ACCOUNT&resourceId=" + accountId);
	}

}

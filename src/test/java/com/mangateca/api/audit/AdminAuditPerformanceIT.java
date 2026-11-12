package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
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

/** SC-003: la primera página responde en menos de 1 s con 100.000 entradas, con y sin filtros. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminAuditPerformanceIT {

	private static final int ENTRIES = 100_000;

	private static final Duration LIMIT = Duration.ofSeconds(1);

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private final UUID actor = UUID.randomUUID();

	private final UUID otherActor = UUID.randomUUID();

	@AfterEach
	void cleanUp() {
		new AuditTestData(this.jdbc).deleteByActor(this.actor);
		new AuditTestData(this.jdbc).deleteByActor(this.otherActor);
	}

	@Test
	@DisplayName("SC-003: con 100.000 entradas, cada consulta de la primera página tarda menos de 1 s")
	void firstPageRespondsInUnderOneSecond() {
		AuditTestData data = new AuditTestData(this.jdbc);
		UUID resource = UUID.randomUUID();
		data.insertMany(ENTRIES, this.actor, resource);
		data.insertMany(ENTRIES / 100, this.otherActor, UUID.randomUUID());
		jdbc.sql("ANALYZE admin_audit_entries").update();
		AuditTestClient audit = new AuditTestClient(this.client);
		String token = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "perf@mangateca.com");
		Instant from = Instant.now().minusSeconds(3600);
		Instant to = Instant.now();
		audit.list(token, "size=20"); // calentamiento

		List<String> queries = List.of("size=20", "actorId=" + this.actor,
				"resourceType=PRODUCT&resourceId=" + resource, "changeType=PRODUCT_PRICE",
				"actorId=" + this.actor + "&from=" + from + "&to=" + to);

		for (String query : queries) {
			long start = System.nanoTime();
			EntityExchangeResult<String> result = audit.list(token, query);
			Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

			assertThat(result.getStatus().value()).as(query).isEqualTo(200);
			assertThat(elapsed).as(query + " tardó " + elapsed.toMillis() + " ms").isLessThan(LIMIT);
		}
	}

}

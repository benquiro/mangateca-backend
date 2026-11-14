package com.mangateca.api.order.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.order.payment.WebhookSigner;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WebhookSignatureVerifierTests {

	private static final String SECRET = "test-webhook-secret-not-for-production-32b";

	private static final String OTHER_SECRET = "other-webhook-secret-not-for-production-32";

	private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");

	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(SECRET, CLOCK);

	private final WebhookSigner signer = new WebhookSigner(SECRET);

	@Test
	@DisplayName("FR-021 / R4: firma válida generada por WebhookSigner con el manifiesto exacto es aceptada")
	void acceptsValidSignature() {
		long ts = NOW.toEpochMilli();
		String header = signer.sign("sim_123", "req-1", ts);

		assertThat(WebhookSigner.manifest("sim_123", "req-1", ts))
			.isEqualTo("id:sim_123;request-id:req-1;ts:" + ts + ";");
		assertThat(verifier.verify(header, "req-1", "sim_123")).isTrue();
	}

	@Test
	@DisplayName("FR-021 / FR-022: rechaza cabeceras ausentes, malformadas, hex inválido o de otro secreto/contenido")
	void rejectsInvalidOrTamperedSignatures() {
		long ts = NOW.toEpochMilli();
		String header = signer.sign("sim_123", "req-1", ts);
		String otherHeader = new WebhookSigner(OTHER_SECRET).sign("sim_123", "req-1", ts);

		assertThat(verifier.verify(null, "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify("", "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify("v1=abcd", "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify("ts=" + ts, "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify("ts=notanumber,v1=" + "00".repeat(32), "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify("ts=" + ts + ",v1=zzzz", "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify("ts=" + ts + ",v1=abcd", "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify(otherHeader, "req-1", "sim_123")).isFalse();
		assertThat(verifier.verify(header, "req-2", "sim_123")).isFalse();
		assertThat(verifier.verify(header, "req-1", "sim_999")).isFalse();
		assertThat(verifier.verify(header, null, "sim_123")).isFalse();
		assertThat(verifier.verify(header, "req-1", null)).isFalse();
	}

	@Test
	@DisplayName("FR-022 / R4: ventana simétrica de 5 minutos exactos (5 min OK, 5 min + 1 ms rechazado)")
	void enforcesFiveMinuteWindow() {
		long fiveMinutesMs = 5 * 60 * 1000L;
		long pastExact = NOW.minusMillis(fiveMinutesMs).toEpochMilli();
		long pastExpired = NOW.minusMillis(fiveMinutesMs + 1).toEpochMilli();
		long futureExact = NOW.plusMillis(fiveMinutesMs).toEpochMilli();
		long futureExpired = NOW.plusMillis(fiveMinutesMs + 1).toEpochMilli();

		assertThat(verifier.verify(signer.sign("sim_1", "req-1", pastExact), "req-1", "sim_1")).isTrue();
		assertThat(verifier.verify(signer.sign("sim_1", "req-1", pastExpired), "req-1", "sim_1")).isFalse();
		assertThat(verifier.verify(signer.sign("sim_1", "req-1", futureExact), "req-1", "sim_1")).isTrue();
		assertThat(verifier.verify(signer.sign("sim_1", "req-1", futureExpired), "req-1", "sim_1")).isFalse();
	}
}

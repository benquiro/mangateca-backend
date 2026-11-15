package com.mangateca.api.order.application.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PaymentFingerprintsTests {

	private static final String SECRET = "test-webhook-secret-not-for-production-32b";

	private static final String OTHER_SECRET = "other-webhook-secret-not-for-production-32";

	@Test
	@DisplayName("FR-017: huella de 32 bytes determinista, sensible a orden, token y secreto, sin el token en claro")
	void computesDeterministicHmacFingerprint() {
		PaymentFingerprints fingerprints = new PaymentFingerprints(SECRET);
		PaymentFingerprints otherSecret = new PaymentFingerprints(OTHER_SECRET);
		UUID orderA = UUID.fromString("11111111-1111-1111-1111-111111111111");
		UUID orderB = UUID.fromString("22222222-2222-2222-2222-222222222222");
		String token = "tok_secret_visa_1234";

		byte[] fp1 = fingerprints.fingerprint(orderA, token);
		byte[] fp2 = fingerprints.fingerprint(orderA, token);

		assertThat(fp1).hasSize(32).isEqualTo(fp2);
		assertThat(new String(fp1, StandardCharsets.ISO_8859_1)).doesNotContain("tok_secret");
		assertThat(fingerprints.fingerprint(orderB, token)).isNotEqualTo(fp1);
		assertThat(fingerprints.fingerprint(orderA, "tok_other")).isNotEqualTo(fp1);
		assertThat(otherSecret.fingerprint(orderA, token)).isNotEqualTo(fp1);
	}

	@Test
	@DisplayName("FR-011 / FR-018: clave de cobro de 36 caracteres determinista por (customerId, idempotencyKey)")
	void computesDeterministicChargeKeyPerCustomer() {
		PaymentFingerprints fingerprints = new PaymentFingerprints(SECRET);
		UUID customerA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
		UUID customerB = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

		String keyA1 = fingerprints.chargeKey(customerA, "idem-1");
		String keyA2 = fingerprints.chargeKey(customerA, "idem-1");
		String keyB1 = fingerprints.chargeKey(customerB, "idem-1");
		String keyAOther = fingerprints.chargeKey(customerA, "idem-2");

		assertThat(keyA1).hasSize(36).isEqualTo(keyA2);
		assertThat(keyB1).hasSize(36).isNotEqualTo(keyA1);
		assertThat(keyAOther).hasSize(36).isNotEqualTo(keyA1);
	}
}

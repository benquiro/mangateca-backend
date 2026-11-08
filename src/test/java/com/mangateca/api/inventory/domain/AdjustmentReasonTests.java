package com.mangateca.api.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AdjustmentReasonTests {

	@ParameterizedTest(name = "{0} con delta {1} → {2}")
	@CsvSource({ "RESTOCK, -1, false", "RESTOCK, 0, false", "RESTOCK, 1, true", "CORRECTION, -1, true",
			"CORRECTION, 0, false", "CORRECTION, 1, true", "LOSS, -1, true", "LOSS, 0, false", "LOSS, 1, false" })
	@DisplayName("FR-005: cada motivo acepta solo el signo de delta que le corresponde")
	void shouldAcceptOnlyCompatibleSign(AdjustmentReason reason, int delta, boolean accepted) {
		assertThat(reason.accepts(delta)).isEqualTo(accepted);
	}

	@Test
	@DisplayName("FR-005: los motivos son exactamente RESTOCK, CORRECTION y LOSS")
	void shouldDefineExactlyThreeReasons() {
		assertThat(AdjustmentReason.values()).containsExactly(AdjustmentReason.RESTOCK, AdjustmentReason.CORRECTION,
				AdjustmentReason.LOSS);
	}

}

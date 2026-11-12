package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Feature 016 US3: la credencial del recolector se compara sin hash de coste alto. */
class CollectorPasswordEncoderTests {

	private final CollectorPasswordEncoder encoder = new CollectorPasswordEncoder();

	@Test
	@DisplayName("FR-022: acepta la contraseña configurada y rechaza cualquier otra, vacía o nula")
	void shouldMatchOnlyTheConfiguredPassword() {
		String encoded = this.encoder.encode("test-collector-secret");

		assertThat(this.encoder.matches("test-collector-secret", encoded)).isTrue();
		assertThat(this.encoder.matches("test-collector-secreT", encoded)).isFalse();
		assertThat(this.encoder.matches("", encoded)).isFalse();
		assertThat(this.encoder.matches(null, encoded)).isFalse();
		assertThat(this.encoder.matches("test-collector-secret", null)).isFalse();
	}

	@Test
	@DisplayName("FR-022: la forma codificada no contiene la contraseña en claro")
	void shouldNotKeepThePlainPassword() {
		assertThat(this.encoder.encode("test-collector-secret")).doesNotContain("test-collector-secret").hasSize(64);
	}

}

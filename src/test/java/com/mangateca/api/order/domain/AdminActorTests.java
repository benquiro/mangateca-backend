package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AdminActorTests {

	@Test
	@DisplayName("data-model §4: id y correo válidos")
	void shouldCreateActor() {
		UUID id = UUID.randomUUID();
		String email = "x".repeat(242) + "@example.com";

		AdminActor actor = new AdminActor(id, email);

		assertThat(actor.id()).isEqualTo(id);
		assertThat(actor.email()).hasSize(254);
	}

	@Test
	@DisplayName("data-model §4: id y correo obligatorios")
	void shouldRequireIdAndEmail() {
		assertThatThrownBy(() -> new AdminActor(null, "admin@example.com"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AdminActor(UUID.randomUUID(), null)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("data-model §4: correo en blanco o de más de 254 caracteres se rechaza")
	void shouldRejectInvalidEmail() {
		assertThatThrownBy(() -> new AdminActor(UUID.randomUUID(), "  ")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AdminActor(UUID.randomUUID(), "x".repeat(243) + "@example.com"))
			.isInstanceOf(IllegalArgumentException.class);
	}

}

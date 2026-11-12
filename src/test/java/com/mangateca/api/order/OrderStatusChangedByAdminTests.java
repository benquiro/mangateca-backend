package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Invariantes del evento {@link OrderStatusChangedByAdmin}. */
class OrderStatusChangedByAdminTests {

	private static final UUID ORDER = UUID.randomUUID();

	private static final UUID ADMIN = UUID.randomUUID();

	private static final Instant AT = Instant.parse("2026-11-12T10:00:00Z");

	@Test
	@DisplayName("Un evento válido conserva sus datos; nota y referencia de reembolso pueden ser nulas")
	void acceptsValidEvent() {
		OrderStatusChangedByAdmin event = new OrderStatusChangedByAdmin(ORDER, "PAID", "SHIPPED", null, null, ADMIN,
				"a@b.c", AT);

		assertThat(event.previousStatus()).isEqualTo("PAID");
		assertThat(event.newStatus()).isEqualTo("SHIPPED");
		assertThat(event.note()).isNull();
		assertThat(event.refundReference()).isNull();
	}

	@Test
	@DisplayName("Orden, estados, autor, correo o instante nulos → NullPointerException")
	void rejectsNullRequiredComponents() {
		assertThatNullPointerException()
			.isThrownBy(() -> new OrderStatusChangedByAdmin(null, "PAID", "SHIPPED", null, null, ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, null, "SHIPPED", null, null, ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", null, null, null, ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", "SHIPPED", null, null, null, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", "SHIPPED", null, null, ADMIN, null, AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", "SHIPPED", null, null, ADMIN, "a@b.c", null));
	}

	@Test
	@DisplayName("Estado anterior igual al nuevo, estados o correo en blanco → IllegalArgumentException")
	void rejectsEqualStatusesAndBlankText() {
		assertThatThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", "PAID", null, null, ADMIN, "a@b.c", AT))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, " ", "SHIPPED", null, null, ADMIN, "a@b.c", AT))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", " ", null, null, ADMIN, "a@b.c", AT))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new OrderStatusChangedByAdmin(ORDER, "PAID", "SHIPPED", null, null, ADMIN, " ", AT))
			.isInstanceOf(IllegalArgumentException.class);
	}

}

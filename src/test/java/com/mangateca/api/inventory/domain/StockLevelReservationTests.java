package com.mangateca.api.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class StockLevelReservationTests {

	private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");

	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	private static final UUID ORDER_ID = UUID.randomUUID();

	@Test
	@DisplayName("FR-004 / FR-022: reservar 2 de 5 deja 3 y registra un movimiento ORDER sin administrador")
	void shouldReserveStock() {
		StockLevel stock = StockLevelFixtures.withQuantity(UUID.randomUUID(), 5);
		long version = stock.getVersion();

		StockMovement movement = stock.reserve(2, ORDER_ID, CLOCK);

		assertThat(stock.getQuantity()).isEqualTo(3);
		assertThat(stock.getUpdatedAt()).isEqualTo(NOW);
		assertThat(movement.getReason()).isEqualTo(MovementReason.ORDER);
		assertThat(movement.getDelta()).isEqualTo(-2);
		assertThat(movement.getQuantityAfter()).isEqualTo(3);
		assertThat(movement.getOrderId()).isEqualTo(ORDER_ID);
		assertThat(movement.getAdminId()).isNull();
		assertThat(movement.getAdminEmail()).isNull();
		assertThat(movement.getStockVersion()).isEqualTo(version + 1);
		assertThat(movement.getCreatedAt()).isEqualTo(NOW);
		assertThat(movement.getProductId()).isEqualTo(stock.getProductId());
	}

	@Test
	@DisplayName("FR-004: reservar más de lo disponible lanza InsufficientStockException sin modificar el stock")
	void shouldRejectReservationBelowZero() {
		StockLevel stock = StockLevelFixtures.withQuantity(UUID.randomUUID(), 1);
		Instant updatedAt = stock.getUpdatedAt();

		assertThatThrownBy(() -> stock.reserve(2, ORDER_ID, CLOCK)).isInstanceOf(InsufficientStockException.class);

		assertThat(stock.getQuantity()).isOne();
		assertThat(stock.getUpdatedAt()).isEqualTo(updatedAt);
	}

	@Test
	@DisplayName("data-model §6: reservar 0 unidades lanza IllegalArgumentException")
	void shouldRejectZeroReservation() {
		StockLevel stock = StockLevelFixtures.withQuantity(UUID.randomUUID(), 5);

		assertThatThrownBy(() -> stock.reserve(0, ORDER_ID, CLOCK)).isInstanceOf(IllegalArgumentException.class);
		assertThat(stock.getQuantity()).isEqualTo(5);
	}

	@Test
	@DisplayName("FR-015 / FR-022: liberar 2 sobre 3 deja 5 y registra un movimiento RELEASE sin administrador")
	void shouldReleaseStock() {
		StockLevel stock = StockLevelFixtures.withQuantity(UUID.randomUUID(), 3);
		long version = stock.getVersion();

		StockMovement movement = stock.release(2, ORDER_ID, CLOCK);

		assertThat(stock.getQuantity()).isEqualTo(5);
		assertThat(stock.getUpdatedAt()).isEqualTo(NOW);
		assertThat(movement.getReason()).isEqualTo(MovementReason.RELEASE);
		assertThat(movement.getDelta()).isEqualTo(2);
		assertThat(movement.getQuantityAfter()).isEqualTo(5);
		assertThat(movement.getOrderId()).isEqualTo(ORDER_ID);
		assertThat(movement.getAdminId()).isNull();
		assertThat(movement.getAdminEmail()).isNull();
		assertThat(movement.getStockVersion()).isEqualTo(version + 1);
	}

	@Test
	@DisplayName("data-model §6: liberar por encima de Integer.MAX_VALUE lanza IllegalArgumentException sin cambios")
	void shouldRejectReleaseOverflow() {
		StockLevel stock = StockLevelFixtures.withQuantity(UUID.randomUUID(), 0);
		ReflectionTestUtils.setField(stock, "quantity", Integer.MAX_VALUE - 1);

		assertThatThrownBy(() -> stock.release(2, ORDER_ID, CLOCK)).isInstanceOf(IllegalArgumentException.class);
		assertThat(stock.getQuantity()).isEqualTo(Integer.MAX_VALUE - 1);
	}

	@Test
	@DisplayName("data-model §6: liberar 0 unidades lanza IllegalArgumentException")
	void shouldRejectZeroRelease() {
		StockLevel stock = StockLevelFixtures.withQuantity(UUID.randomUUID(), 3);

		assertThatThrownBy(() -> stock.release(0, ORDER_ID, CLOCK)).isInstanceOf(IllegalArgumentException.class);
		assertThat(stock.getQuantity()).isEqualTo(3);
	}

}

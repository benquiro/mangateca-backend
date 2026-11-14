package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** FR-003, FR-012, FR-014, FR-022..FR-025, data-model §2: invariantes de envío, despacho y corrección en Order. */
class OrderShippingTests {

	private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");

	private static final Instant LATER = NOW.plusSeconds(120);

	private static final AdminActor ADMIN = new AdminActor(UUID.randomUUID(), "admin@mangateca.cl");

	private static final AdminActor OTHER_ADMIN = new AdminActor(UUID.randomUUID(), "admin2@mangateca.cl");

	private static final ShippingAddress ADDRESS = new ShippingAddress("Ana", "Calle 1", null, "Providencia",
			"Metropolitana", "+56911111111");

	private static Order placeWithShipping(BigDecimal shippingCost) {
		return Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
				List.of(OrderLine.of(UUID.randomUUID(), "Manga 1", new BigDecimal("10000"), 2)),
				shippingCost, NOW);
	}

	@Test
	@DisplayName("Order.place con envío 3990 suma envío al total y fija shippingCost")
	void placeAddsShippingCostToTotal() {
		Order order = placeWithShipping(new BigDecimal("3990"));

		assertThat(order.getShippingCost()).isEqualByComparingTo("3990");
		assertThat(order.getProductsSubtotal()).isEqualByComparingTo("20000");
		assertThat(order.getTotal()).isEqualByComparingTo("23990");
	}

	@Test
	@DisplayName("Order.place con envío 0 deja total igual a suma de líneas")
	void placeWithFreeShippingLeavesTotalEqualToLines() {
		Order order = placeWithShipping(BigDecimal.ZERO);

		assertThat(order.getShippingCost()).isEqualByComparingTo("0");
		assertThat(order.getProductsSubtotal()).isEqualByComparingTo("20000");
		assertThat(order.getTotal()).isEqualByComparingTo("20000");
	}

	@Test
	@DisplayName("Order.place con envío negativo lanza IllegalArgumentException")
	void placeRejectsNegativeShippingCost() {
		assertThatIllegalArgumentException().isThrownBy(() -> placeWithShipping(new BigDecimal("-1")));
	}

	@Test
	@DisplayName("ship desde PAID guarda Shipment con shippedAt=now y registra cambio a SHIPPED")
	void shipFromPaidRecordsShipmentAndStatusChange() {
		Order order = placeWithShipping(new BigDecimal("3990"));
		order.markPaid(NOW.plusSeconds(30));
		Shipment shipment = Shipment.of(Carrier.CHILEXPRESS, new TrackingNumber("99123456789"), LATER);

		order.ship(ADMIN, shipment, new StatusNote("Caja 1"), LATER);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.SHIPPED);
		assertThat(order.getShipment()).isNotNull();
		assertThat(order.getShipment().getCarrier()).isEqualTo(Carrier.CHILEXPRESS);
		assertThat(order.getShipment().getTrackingNumber()).isEqualTo("99123456789");
		assertThat(order.getShipment().getShippedAt()).isEqualTo(LATER);
		assertThat(order.getStatusHistory()).last().satisfies(change -> {
			assertThat(change.getStatus()).isEqualTo(OrderStatus.SHIPPED);
			assertThat(change.getNote()).isEqualTo("Caja 1");
			assertThat(change.getAdminId()).isEqualTo(ADMIN.id());
		});
	}

	@Test
	@DisplayName("ship con Shipment nulo lanza IllegalArgumentException sin modificar la orden")
	void shipRejectsNullShipmentWithoutChanges() {
		Order order = placeWithShipping(new BigDecimal("3990"));
		order.markPaid(NOW.plusSeconds(30));
		int historySize = order.getStatusHistory().size();

		assertThatIllegalArgumentException().isThrownBy(() -> order.ship(ADMIN, null, null, LATER));

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getShipment()).isNull();
		assertThat(order.getStatusHistory()).hasSize(historySize);
	}

	@ParameterizedTest
	@EnumSource(value = OrderStatus.class, names = { "PENDING_PAYMENT", "SHIPPED", "DELIVERED", "CANCELLED" })
	@DisplayName("ship fuera de PAID lanza OrderTransitionException sin guardar despacho")
	void shipOutsidePaidThrowsTransitionExceptionWithoutChanges(OrderStatus status) {
		Order order = placeWithShipping(new BigDecimal("3990"));
		switch (status) {
			case PENDING_PAYMENT -> {
			}
			case SHIPPED -> {
				order.markPaid(NOW.plusSeconds(1));
				order.ship(ADMIN, Shipment.of(Carrier.STARKEN, new TrackingNumber("ST-1111"), NOW.plusSeconds(2)), null,
						NOW.plusSeconds(2));
			}
			case DELIVERED -> {
				order.markPaid(NOW.plusSeconds(1));
				order.ship(ADMIN, Shipment.of(Carrier.STARKEN, new TrackingNumber("ST-1111"), NOW.plusSeconds(2)), null,
						NOW.plusSeconds(2));
				order.deliver(ADMIN, null, NOW.plusSeconds(3));
			}
			case CANCELLED -> order.cancel(CancellationReason.CUSTOMER, NOW.plusSeconds(1));
			case PAID -> throw new IllegalStateException();
		}
		Shipment previousShipment = order.getShipment();

		assertThatThrownBy(() -> order.ship(ADMIN,
				Shipment.of(Carrier.BLUE_EXPRESS, new TrackingNumber("BX-9999"), LATER), null, LATER))
			.isInstanceOf(OrderTransitionException.class);
		assertThat(order.getStatus()).isEqualTo(status);
		assertThat(order.getShipment()).isEqualTo(previousShipment);
	}

	@Test
	@DisplayName("deliver conserva el Shipment intacto")
	void deliverPreservesShipment() {
		Order order = placeWithShipping(new BigDecimal("3990"));
		order.markPaid(NOW.plusSeconds(10));
		Shipment shipment = Shipment.of(Carrier.CORREOS_CHILE, new TrackingNumber("CC-12345"), NOW.plusSeconds(20));
		order.ship(ADMIN, shipment, null, NOW.plusSeconds(20));

		order.deliver(ADMIN, null, LATER);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
		assertThat(order.getShipment()).isEqualTo(shipment);
	}

	@Test
	@DisplayName("correctShipment en SHIPPED registra correcciones secuenciales, conserva shippedAt y devuelve false si no hay cambio")
	void correctShipmentRecordsHistoryAndHandlesNoOp() {
		Order order = placeWithShipping(new BigDecimal("3990"));
		order.markPaid(NOW.plusSeconds(10));
		Instant shippedAt = NOW.plusSeconds(20);
		order.ship(ADMIN, Shipment.of(Carrier.CHILEXPRESS, new TrackingNumber("99123456789"), shippedAt), null,
				shippedAt);

		boolean firstChanged = order.correctShipment(ADMIN, Carrier.CHILEXPRESS, new TrackingNumber("99123456780"),
				LATER);
		boolean noChange = order.correctShipment(ADMIN, Carrier.CHILEXPRESS, new TrackingNumber("99123456780"),
				LATER.plusSeconds(10));
		boolean secondChanged = order.correctShipment(OTHER_ADMIN, Carrier.STARKEN, new TrackingNumber("ST-7777"),
				LATER.plusSeconds(20));

		assertThat(firstChanged).isTrue();
		assertThat(noChange).isFalse();
		assertThat(secondChanged).isTrue();
		assertThat(order.getShipment()).isNotNull();
		assertThat(order.getShipment().getCarrier()).isEqualTo(Carrier.STARKEN);
		assertThat(order.getShipment().getTrackingNumber()).isEqualTo("ST-7777");
		assertThat(order.getShipment().getShippedAt()).isEqualTo(shippedAt);
		assertThat(order.getShipmentCorrections()).hasSize(2);
		assertThat(order.getShipmentCorrections().get(0)).satisfies(c -> {
			assertThat(c.getSequence()).isEqualTo(1);
			assertThat(c.getAdminId()).isEqualTo(ADMIN.id());
			assertThat(c.getAdminEmail()).isEqualTo(ADMIN.email());
			assertThat(c.getPreviousCarrier()).isEqualTo(Carrier.CHILEXPRESS);
			assertThat(c.getPreviousTrackingNumber()).isEqualTo("99123456789");
			assertThat(c.getCarrier()).isEqualTo(Carrier.CHILEXPRESS);
			assertThat(c.getTrackingNumber()).isEqualTo("99123456780");
			assertThat(c.getCorrectedAt()).isEqualTo(LATER);
		});
		assertThat(order.getShipmentCorrections().get(1)).satisfies(c -> {
			assertThat(c.getSequence()).isEqualTo(2);
			assertThat(c.getAdminId()).isEqualTo(OTHER_ADMIN.id());
			assertThat(c.getPreviousCarrier()).isEqualTo(Carrier.CHILEXPRESS);
			assertThat(c.getPreviousTrackingNumber()).isEqualTo("99123456780");
			assertThat(c.getCarrier()).isEqualTo(Carrier.STARKEN);
			assertThat(c.getTrackingNumber()).isEqualTo("ST-7777");
			assertThat(c.getCorrectedAt()).isEqualTo(LATER.plusSeconds(20));
		});
	}

	@Test
	@DisplayName("correctShipment en orden SHIPPED sin despacho previo usa anteriores nulos y shippedAt del cambio a SHIPPED")
	void correctShipmentOnLegacyShippedOrderWithoutShipment() throws Exception {
		Order order = placeWithShipping(BigDecimal.ZERO);
		order.markPaid(NOW.plusSeconds(10));
		Instant legacyShippedAt = NOW.plusSeconds(20);
		order.ship(ADMIN, Shipment.of(Carrier.CHILEXPRESS, new TrackingNumber("TEMP-1234"), legacyShippedAt), null,
				legacyShippedAt);
		// Simula una orden SHIPPED previa a la 029 (sin columnas de despacho en BD).
		var shipmentField = Order.class.getDeclaredField("shipment");
		shipmentField.setAccessible(true);
		shipmentField.set(order, null);

		boolean changed = order.correctShipment(ADMIN, Carrier.BLUE_EXPRESS, new TrackingNumber("BX-4444"), LATER);

		assertThat(changed).isTrue();
		assertThat(order.getShipment()).isNotNull();
		assertThat(order.getShipment().getCarrier()).isEqualTo(Carrier.BLUE_EXPRESS);
		assertThat(order.getShipment().getTrackingNumber()).isEqualTo("BX-4444");
		assertThat(order.getShipment().getShippedAt()).isEqualTo(legacyShippedAt);
		assertThat(order.getShipmentCorrections()).singleElement().satisfies(c -> {
			assertThat(c.getSequence()).isEqualTo(1);
			assertThat(c.getPreviousCarrier()).isNull();
			assertThat(c.getPreviousTrackingNumber()).isNull();
			assertThat(c.getCarrier()).isEqualTo(Carrier.BLUE_EXPRESS);
			assertThat(c.getTrackingNumber()).isEqualTo("BX-4444");
		});
	}

	@ParameterizedTest
	@EnumSource(value = OrderStatus.class, names = { "PENDING_PAYMENT", "PAID", "DELIVERED", "CANCELLED" })
	@DisplayName("correctShipment fuera de SHIPPED lanza OrderTransitionException sin cambios")
	void correctShipmentOutsideShippedThrowsTransitionException(OrderStatus status) {
		Order order = placeWithShipping(new BigDecimal("3990"));
		switch (status) {
			case PENDING_PAYMENT -> {
			}
			case PAID -> order.markPaid(NOW.plusSeconds(1));
			case DELIVERED -> {
				order.markPaid(NOW.plusSeconds(1));
				order.ship(ADMIN, Shipment.of(Carrier.STARKEN, new TrackingNumber("ST-1111"), NOW.plusSeconds(2)), null,
						NOW.plusSeconds(2));
				order.deliver(ADMIN, null, NOW.plusSeconds(3));
			}
			case CANCELLED -> order.cancel(CancellationReason.CUSTOMER, NOW.plusSeconds(1));
			case SHIPPED -> throw new IllegalStateException();
		}

		assertThatThrownBy(() -> order.correctShipment(ADMIN, Carrier.CHILEXPRESS, new TrackingNumber("99123456789"),
				LATER))
			.isInstanceOf(OrderTransitionException.class);
		assertThat(order.getShipmentCorrections()).isEmpty();
	}

}

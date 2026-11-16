package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import com.mangateca.api.catalog.Money;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class OrderTests {

	private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");

	private static final Instant LATER = NOW.plusSeconds(60);

	private static final UUID P1 = UUID.randomUUID();

	private static final UUID P2 = UUID.randomUUID();

	private static final AdminActor ACTOR = new AdminActor(UUID.randomUUID(), "x-admin@example.com");

	private static final ShippingAddress ADDRESS = new ShippingAddress("Ana", "Calle 1", null, "Providencia",
			"Metropolitana", "+56911111111");

	private static final Shipment SHIPMENT = Shipment.of(Carrier.CHILEXPRESS, new TrackingNumber("99123456789"), NOW);

	private static Order placed() {
		return Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
				List.of(OrderLine.of(P1, "Uno", Money.clp(1050), 2),
						OrderLine.of(P2, "Dos", Money.clp(300), 3)),
				Money.zero(), NOW);
	}

	private static Order inStatus(OrderStatus status) {
		Order order = placed();
		switch (status) {
			case PENDING_PAYMENT -> {
			}
			case PAID -> order.markPaid(NOW);
			case SHIPPED -> {
				order.markPaid(NOW);
				order.ship(ACTOR, SHIPMENT, null, NOW);
			}
			case DELIVERED -> {
				order.markPaid(NOW);
				order.ship(ACTOR, SHIPMENT, null, NOW);
				order.deliver(ACTOR, null, NOW);
			}
			case CANCELLED -> order.cancel(CancellationReason.CUSTOMER, NOW);
		}
		return order;
	}

	/** Orden pagada con un intento APPROVED por el total (3000). */
	private static Order paidWithAttempt() {
		Order order = placed();
		order.startPayment(pendingAttempt("ref-APPROVED"));
		order.approvePayment("ref-APPROVED", LATER);
		return order;
	}

	private static PaymentAttempt pendingAttempt(String gatewayReference) {
		return PaymentAttempt.pending(Money.clp(3000), gatewayReference, "gk-" + gatewayReference, LATER);
	}

	@Nested
	class Place {

		@Test
		@DisplayName("FR-003 / FR-006: calcula totales, fija el plazo de pago y registra el primer cambio de estado")
		void shouldPlaceOrder() {
			UUID id = UUID.randomUUID();
			UUID customer = UUID.randomUUID();

			Order order = Order.place(id, customer, "c@example.com", ADDRESS,
					List.of(OrderLine.of(P1, "Uno", Money.clp(1050), 2),
							OrderLine.of(P2, "Dos", Money.clp(300), 3)),
					Money.zero(), NOW);

			assertThat(order.getId()).isEqualTo(id);
			assertThat(order.getCustomerId()).isEqualTo(customer);
			assertThat(order.getCustomerEmail()).isEqualTo("c@example.com");
			assertThat(order.getShippingAddress()).isEqualTo(ADDRESS);
			assertThat(order.getTotal()).isEqualTo(Money.clp(3000));
			assertThat(order.getTotalQuantity()).isEqualTo(5);
			assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
			assertThat(order.getCancellationReason()).isNull();
			assertThat(order.getCreatedAt()).isEqualTo(NOW);
			assertThat(order.getUpdatedAt()).isEqualTo(NOW);
			assertThat(Order.PAYMENT_WINDOW).isEqualTo(Duration.ofMinutes(30));
			assertThat(order.getPaymentDeadline()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
			assertThat(order.getLines()).extracting(OrderLine::getProductId, OrderLine::getPosition)
				.containsExactly(tuple(P1, 1), tuple(P2, 2));
			assertThat(order.getStatusHistory()).singleElement().satisfies(change -> {
				assertThat(change.getSequence()).isEqualTo(1);
				assertThat(change.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
				assertThat(change.getCancellationReason()).isNull();
				assertThat(change.getChangedAt()).isEqualTo(NOW);
			});
			assertThat(order.getPaymentAttempts()).isEmpty();
		}

		@Test
		@DisplayName("data-model §1: sin líneas o con un producto repetido se rechaza")
		void shouldRejectEmptyOrDuplicatedLines() {
			assertThatThrownBy(
					() -> Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS, List.of(),
							Money.zero(), NOW))
				.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
					List.of(OrderLine.of(P1, "Uno", Money.clp(1), 1), OrderLine.of(P1, "Uno", Money.clp(1), 2)),
					Money.zero(), NOW))
				.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("data-model §1: cantidades por producto de las líneas")
		void shouldExposeQuantitiesByProduct() {
			assertThat(placed().quantitiesByProduct()).containsExactly(entry(P1, 2),
					entry(P2, 3));
		}

	}

	@Nested
	class PaymentDeadline {

		@Test
		@DisplayName("FR-014: vence exactamente a los 30 minutos y no antes")
		void shouldBeOverdueFromDeadline() {
			Order order = placed();

			assertThat(order.isPaymentOverdue(NOW.plus(Duration.ofMinutes(29)))).isFalse();
			assertThat(order.isPaymentOverdue(NOW.plus(Duration.ofMinutes(30)))).isTrue();
			assertThat(order.isPaymentOverdue(NOW.plus(Duration.ofMinutes(31)))).isTrue();
		}

		@Test
		@DisplayName("FR-014: fuera de PENDING_PAYMENT nunca está vencida")
		void shouldNeverBeOverdueOutsidePending() {
			Instant late = NOW.plus(Duration.ofHours(2));

			assertThat(inStatus(OrderStatus.PAID).isPaymentOverdue(late)).isFalse();
			assertThat(inStatus(OrderStatus.CANCELLED).isPaymentOverdue(late)).isFalse();
		}

	}

	@Nested
	class Transitions {

		@Test
		@DisplayName("FR-016 / FR-017: markPaid, ship y deliver avanzan el estado y el historial")
		void shouldAdvanceThroughHappyPath() {
			Order order = placed();

			order.markPaid(NOW.plusSeconds(1));
			order.ship(ACTOR, SHIPMENT, null, NOW.plusSeconds(2));
			order.deliver(ACTOR, null, NOW.plusSeconds(3));

			assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
			assertThat(order.getUpdatedAt()).isEqualTo(NOW.plusSeconds(3));
			assertThat(order.getStatusHistory())
				.extracting(OrderStatusChange::getSequence, OrderStatusChange::getStatus, OrderStatusChange::getChangedAt)
				.containsExactly(tuple(1, OrderStatus.PENDING_PAYMENT, NOW),
						tuple(2, OrderStatus.PAID, NOW.plusSeconds(1)),
						tuple(3, OrderStatus.SHIPPED, NOW.plusSeconds(2)),
						tuple(4, OrderStatus.DELIVERED, NOW.plusSeconds(3)));
			assertThat(order.getCancellationReason()).isNull();
		}

		@Test
		@DisplayName("FR-013 / FR-014: cancelar fija el motivo en la orden y en el cambio de estado")
		void shouldCancelWithReason() {
			Order order = placed();

			order.cancel(CancellationReason.EXPIRED, LATER);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
			assertThat(order.getCancellationReason()).isEqualTo(CancellationReason.EXPIRED);
			assertThat(order.getUpdatedAt()).isEqualTo(LATER);
			assertThat(order.getStatusHistory()).last().satisfies(change -> {
				assertThat(change.getSequence()).isEqualTo(2);
				assertThat(change.getStatus()).isEqualTo(OrderStatus.CANCELLED);
				assertThat(change.getCancellationReason()).isEqualTo(CancellationReason.EXPIRED);
			});
		}

		static Stream<Arguments> forbidden() {
			Stream.Builder<Arguments> cases = Stream.builder();
			for (OrderStatus from : OrderStatus.values()) {
				for (OrderStatus to : List.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.DELIVERED,
						OrderStatus.CANCELLED)) {
					if (!from.canTransitionTo(to)) {
						cases.add(Arguments.of(from, to));
					}
				}
			}
			return cases.build();
		}

		@ParameterizedTest(name = "{0} → {1}")
		@MethodSource("forbidden")
		@DisplayName("FR-016: una transición no permitida no cambia estado, fecha ni historial")
		void shouldRejectForbiddenTransition(OrderStatus from, OrderStatus to) {
			Order order = inStatus(from);
			Instant updatedAt = order.getUpdatedAt();
			int history = order.getStatusHistory().size();
			Consumer<Order> transition = switch (to) {
				case PAID -> o -> o.markPaid(LATER);
				case SHIPPED -> o -> o.ship(ACTOR, SHIPMENT, null, LATER);
				case DELIVERED -> o -> o.deliver(ACTOR, null, LATER);
				case CANCELLED -> o -> o.cancel(CancellationReason.CUSTOMER, LATER);
				case PENDING_PAYMENT -> throw new IllegalStateException();
			};

			assertThatThrownBy(() -> transition.accept(order)).isInstanceOf(OrderTransitionException.class);

			assertThat(order.getStatus()).isEqualTo(from);
			assertThat(order.getUpdatedAt()).isEqualTo(updatedAt);
			assertThat(order.getStatusHistory()).hasSize(history);
		}

	}

	@Nested
	class RecordPayment {

		@Test
		@DisplayName("FR-003 / FR-009: un intento rechazado se registra y la orden sigue pendiente")
		void shouldKeepPendingOnDeclined() {
			Order order = placed();

			order.startPayment(pendingAttempt("ref-DECLINED"));
			order.declinePayment("ref-DECLINED", LATER);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
			assertThat(order.getPaymentAttempts()).singleElement().satisfies(a -> {
				assertThat(a.getResult()).isEqualTo(PaymentAttemptResult.DECLINED);
				assertThat(a.getAmount()).isEqualTo(Money.clp(3000));
				assertThat(a.getGatewayReference()).isEqualTo("ref-DECLINED");
				assertThat(a.getAttemptedAt()).isEqualTo(LATER);
			});
			assertThat(order.getStatusHistory()).hasSize(1);
		}

		@Test
		@DisplayName("FR-004 / FR-010: un intento aprobado pasa la orden a PAID en la misma llamada")
		void shouldMarkPaidOnApproved() {
			Order order = placed();
			order.startPayment(pendingAttempt("ref-DECLINED"));
			order.declinePayment("ref-DECLINED", LATER);

			order.startPayment(pendingAttempt("ref-APPROVED"));
			order.approvePayment("ref-APPROVED", LATER);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
			assertThat(order.getUpdatedAt()).isEqualTo(LATER);
			assertThat(order.getPaymentAttempts()).extracting(PaymentAttempt::getResult)
				.containsExactly(PaymentAttemptResult.DECLINED, PaymentAttemptResult.APPROVED);
			assertThat(order.getStatusHistory()).last()
				.extracting(OrderStatusChange::getStatus)
				.isEqualTo(OrderStatus.PAID);
		}

		@Test
		@DisplayName("FR-004: nunca un segundo intento aprobado")
		void shouldRejectSecondApproved() {
			Order order = placed();
			order.startPayment(pendingAttempt("ref-APPROVED"));
			order.approvePayment("ref-APPROVED", LATER);

			assertThatThrownBy(() -> order.startPayment(pendingAttempt("ref-APPROVED-2")))
				.isInstanceOf(OrderTransitionException.class);
			assertThat(order.getPaymentAttempts()).hasSize(1);
		}

		static Stream<OrderStatus> notPending() {
			return Stream.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.DELIVERED, OrderStatus.CANCELLED);
		}

		@ParameterizedTest
		@MethodSource("notPending")
		@DisplayName("FR-006 / FR-016: cualquier intento fuera de PENDING_PAYMENT se rechaza sin registrarse")
		void shouldRejectAttemptOutsidePending(OrderStatus status) {
			Order order = inStatus(status);

			assertThatThrownBy(() -> order.startPayment(pendingAttempt("ref-1")))
				.isInstanceOf(OrderTransitionException.class);
			assertThat(order.getPaymentAttempts()).isEmpty();
			assertThat(order.getStatus()).isEqualTo(status);
		}

	}

	@Nested
	class AdminChanges {

		@Test
		@DisplayName("008 FR-011: ship y deliver registran autor y nota (o nota nula)")
		void shouldRecordAuthorAndNoteOnDispatch() {
			Order order = paidWithAttempt();
			AdminActor other = new AdminActor(UUID.randomUUID(), "y-admin@example.com");

			order.ship(ACTOR, SHIPMENT, new StatusNote("  Despachado por Chilexpress 123 "), LATER);
			order.deliver(other, null, LATER.plusSeconds(1));

			List<OrderStatusChange> history = order.getStatusHistory();
			assertThat(history).extracting(OrderStatusChange::getStatus, OrderStatusChange::getAdminId,
					OrderStatusChange::getAdminEmail, OrderStatusChange::getNote)
				.containsExactly(tuple(OrderStatus.PENDING_PAYMENT, null, null, null),
						tuple(OrderStatus.PAID, null, null, null),
						tuple(OrderStatus.SHIPPED, ACTOR.id(), ACTOR.email(), "Despachado por Chilexpress 123"),
						tuple(OrderStatus.DELIVERED, other.id(), other.email(), null));
		}

		@Test
		@DisplayName("008 FR-001: cancelByAdmin desde PENDING_PAYMENT sin referencia → CANCELLED/ADMIN, sin reembolso")
		void shouldCancelPendingOrder() {
			Order order = placed();

			order.cancelByAdmin(ACTOR, new StatusNote("Pedido fraudulento"), null, LATER);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
			assertThat(order.getCancellationReason()).isEqualTo(CancellationReason.ADMIN);
			assertThat(order.getUpdatedAt()).isEqualTo(LATER);
			assertThat(order.getRefund()).isEmpty();
			assertThat(order.getStatusHistory()).last().satisfies(change -> {
				assertThat(change.getSequence()).isEqualTo(2);
				assertThat(change.getStatus()).isEqualTo(OrderStatus.CANCELLED);
				assertThat(change.getCancellationReason()).isEqualTo(CancellationReason.ADMIN);
				assertThat(change.getAdminId()).isEqualTo(ACTOR.id());
				assertThat(change.getAdminEmail()).isEqualTo(ACTOR.email());
				assertThat(change.getNote()).isEqualTo("Pedido fraudulento");
				assertThat(change.getChangedAt()).isEqualTo(LATER);
			});
		}

		@Test
		@DisplayName("008 data-model §1: desde PENDING_PAYMENT con referencia de reembolso se rechaza sin cambios")
		void shouldRejectRefundReferenceOnPendingOrder() {
			Order order = placed();

			assertThatThrownBy(() -> order.cancelByAdmin(ACTOR, new StatusNote("Nota"), "sim_ref", LATER))
				.isInstanceOf(IllegalArgumentException.class);

			assertUnchanged(order, OrderStatus.PENDING_PAYMENT, NOW, 1);
		}

		@Test
		@DisplayName("008 FR-005: desde PAID con referencia crea el reembolso por el total asociado al pago aprobado")
		void shouldCancelPaidOrderWithRefund() {
			Order order = paidWithAttempt();
			PaymentAttempt approved = order.approvedPayment().orElseThrow();
			Instant at = LATER.plusSeconds(10);

			order.cancelByAdmin(ACTOR, new StatusNote("Sin stock del proveedor"), "sim_refund", at);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
			assertThat(order.getCancellationReason()).isEqualTo(CancellationReason.ADMIN);
			assertThat(order.getRefund()).hasValueSatisfying(refund -> {
				assertThat(refund.getAmount()).isEqualTo(order.getTotal());
				assertThat(refund.getPaymentAttempt()).isSameAs(approved);
				assertThat(refund.getGatewayReference()).isEqualTo("sim_refund");
				assertThat(refund.getRefundedAt()).isEqualTo(at);
			});
			assertThat(order.getStatusHistory()).last()
				.extracting(OrderStatusChange::getStatus, OrderStatusChange::getNote)
				.containsExactly(OrderStatus.CANCELLED, "Sin stock del proveedor");
		}

		@Test
		@DisplayName("008 FR-005: desde PAID sin referencia de reembolso se rechaza sin cambios")
		void shouldRequireRefundReferenceOnPaidOrder() {
			Order order = paidWithAttempt();

			assertThatThrownBy(() -> order.cancelByAdmin(ACTOR, new StatusNote("Nota"), null, LATER.plusSeconds(10)))
				.isInstanceOf(IllegalArgumentException.class);

			assertUnchanged(order, OrderStatus.PAID, LATER, 2);
			assertThat(order.getRefund()).isEmpty();
		}

		@ParameterizedTest
		@MethodSource("com.mangateca.api.order.domain.OrderTests#notCancellableByAdmin")
		@DisplayName("008 FR-001: desde SHIPPED, DELIVERED o CANCELLED → OrderTransitionException sin cambios")
		void shouldRejectNotCancellable(OrderStatus status) {
			Order order = inStatus(status);
			Instant updatedAt = order.getUpdatedAt();
			int history = order.getStatusHistory().size();

			assertThatThrownBy(() -> order.cancelByAdmin(ACTOR, new StatusNote("Nota"), "sim_ref", LATER))
				.isInstanceOf(OrderTransitionException.class);
			assertThatThrownBy(() -> order.cancelByAdmin(ACTOR, new StatusNote("Nota"), null, LATER))
				.isInstanceOf(OrderTransitionException.class);

			assertUnchanged(order, status, updatedAt, history);
			assertThat(order.getRefund()).isEmpty();
		}

		@Test
		@DisplayName("008 research R2: cancel(CUSTOMER|EXPIRED) sigue rechazando PAID")
		void shouldKeepRejectingCustomerCancellationOfPaidOrder() {
			Order order = paidWithAttempt();

			assertThatThrownBy(() -> order.cancel(CancellationReason.CUSTOMER, LATER))
				.isInstanceOf(OrderTransitionException.class);
			assertThatThrownBy(() -> order.cancel(CancellationReason.EXPIRED, LATER))
				.isInstanceOf(OrderTransitionException.class);
			assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		}

		@Test
		@DisplayName("008 FR-014: creación, pago y cancelación del cliente o expiración no tienen autor ni nota")
		void shouldNotRecordAuthorOnCustomerOrSystemChanges() {
			Order paid = paidWithAttempt();
			Order cancelled = placed();
			cancelled.cancel(CancellationReason.CUSTOMER, LATER);
			Order expired = placed();
			expired.cancel(CancellationReason.EXPIRED, LATER);

			for (Order order : List.of(paid, cancelled, expired)) {
				assertThat(order.getStatusHistory()).allSatisfy(change -> {
					assertThat(change.getAdminId()).isNull();
					assertThat(change.getAdminEmail()).isNull();
					assertThat(change.getNote()).isNull();
				});
			}
		}

		private void assertUnchanged(Order order, OrderStatus status, Instant updatedAt, int history) {
			assertThat(order.getStatus()).isEqualTo(status);
			assertThat(order.getUpdatedAt()).isEqualTo(updatedAt);
			assertThat(order.getStatusHistory()).hasSize(history);
		}

	}

	static Stream<OrderStatus> notCancellableByAdmin() {
		return Stream.of(OrderStatus.SHIPPED, OrderStatus.DELIVERED, OrderStatus.CANCELLED);
	}

	@Nested
	class ReturnRefundCap {

		@Test
		@DisplayName("deliveredAt es el instante del último cambio a DELIVERED y vacío si la orden no se entregó")
		void shouldExposeDeliveryInstant() {
			assertThat(placed().deliveredAt()).isEmpty();
			assertThat(inStatus(OrderStatus.SHIPPED).deliveredAt()).isEmpty();
			assertThat(inStatus(OrderStatus.DELIVERED).deliveredAt()).contains(NOW);
		}

		@Test
		@DisplayName("lo reembolsado por devoluciones más el importe nuevo hasta el total pagado es válido (FR-026c)")
		void shouldAllowRefundsUpToTotal() {
			Order order = inStatus(OrderStatus.DELIVERED);

			order.requireReturnRefundWithinTotal(Money.zero(), Money.clp(3000));
			order.requireReturnRefundWithinTotal(Money.clp(2000), Money.clp(1000));
		}

		@Test
		@DisplayName("superar el total pagado con lo ya reembolsado más el nuevo importe → IllegalStateException (FR-026c)")
		void shouldRejectRefundsAboveTotal() {
			Order order = inStatus(OrderStatus.DELIVERED);

			assertThatThrownBy(() -> order.requireReturnRefundWithinTotal(Money.clp(2000), Money.clp(1001)))
				.isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> order.requireReturnRefundWithinTotal(Money.zero(), Money.clp(3001)))
				.isInstanceOf(IllegalStateException.class);
		}

	}

}

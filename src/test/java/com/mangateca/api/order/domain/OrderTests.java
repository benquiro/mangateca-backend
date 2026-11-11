package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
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

	private static final ShippingAddress ADDRESS = new ShippingAddress("Ana", "Calle 1", null, "Providencia",
			"Metropolitana", "+56911111111");

	private static Order placed() {
		return Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
				List.of(OrderLine.of(P1, "Uno", BigDecimal.valueOf(1050), 2),
						OrderLine.of(P2, "Dos", BigDecimal.valueOf(300), 3)),
				NOW);
	}

	private static Order inStatus(OrderStatus status) {
		Order order = placed();
		switch (status) {
			case PENDING_PAYMENT -> {
			}
			case PAID -> order.markPaid(NOW);
			case SHIPPED -> {
				order.markPaid(NOW);
				order.ship(NOW);
			}
			case DELIVERED -> {
				order.markPaid(NOW);
				order.ship(NOW);
				order.deliver(NOW);
			}
			case CANCELLED -> order.cancel(CancellationReason.CUSTOMER, NOW);
		}
		return order;
	}

	private static PaymentAttempt attempt(PaymentAttemptResult result) {
		return PaymentAttempt.of(result, BigDecimal.valueOf(3000), "ref-" + result, LATER);
	}

	@Nested
	class Place {

		@Test
		@DisplayName("FR-003 / FR-006: calcula totales, fija el plazo de pago y registra el primer cambio de estado")
		void shouldPlaceOrder() {
			UUID id = UUID.randomUUID();
			UUID customer = UUID.randomUUID();

			Order order = Order.place(id, customer, "c@example.com", ADDRESS,
					List.of(OrderLine.of(P1, "Uno", BigDecimal.valueOf(1050), 2),
							OrderLine.of(P2, "Dos", BigDecimal.valueOf(300), 3)),
					NOW);

			assertThat(order.getId()).isEqualTo(id);
			assertThat(order.getCustomerId()).isEqualTo(customer);
			assertThat(order.getCustomerEmail()).isEqualTo("c@example.com");
			assertThat(order.getShippingAddress()).isEqualTo(ADDRESS);
			assertThat(order.getTotal()).isEqualTo(BigDecimal.valueOf(3000));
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
					() -> Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS, List.of(), NOW))
				.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
					List.of(OrderLine.of(P1, "Uno", BigDecimal.ONE, 1), OrderLine.of(P1, "Uno", BigDecimal.ONE, 2)),
					NOW))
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
			order.ship(NOW.plusSeconds(2));
			order.deliver(NOW.plusSeconds(3));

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
				case SHIPPED -> o -> o.ship(LATER);
				case DELIVERED -> o -> o.deliver(LATER);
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
		@DisplayName("FR-009: un intento rechazado se registra y la orden sigue pendiente")
		void shouldKeepPendingOnDeclined() {
			Order order = placed();

			order.recordPayment(attempt(PaymentAttemptResult.DECLINED));

			assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
			assertThat(order.getPaymentAttempts()).singleElement().satisfies(a -> {
				assertThat(a.getResult()).isEqualTo(PaymentAttemptResult.DECLINED);
				assertThat(a.getAmount()).isEqualTo(BigDecimal.valueOf(3000));
				assertThat(a.getGatewayReference()).isEqualTo("ref-DECLINED");
				assertThat(a.getAttemptedAt()).isEqualTo(LATER);
			});
			assertThat(order.getStatusHistory()).hasSize(1);
		}

		@Test
		@DisplayName("FR-009 / FR-010: un intento aprobado se registra y pasa la orden a PAID en la misma llamada")
		void shouldMarkPaidOnApproved() {
			Order order = placed();
			order.recordPayment(attempt(PaymentAttemptResult.DECLINED));

			order.recordPayment(attempt(PaymentAttemptResult.APPROVED));

			assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
			assertThat(order.getUpdatedAt()).isEqualTo(LATER);
			assertThat(order.getPaymentAttempts()).extracting(PaymentAttempt::getResult)
				.containsExactly(PaymentAttemptResult.DECLINED, PaymentAttemptResult.APPROVED);
			assertThat(order.getStatusHistory()).last()
				.extracting(OrderStatusChange::getStatus)
				.isEqualTo(OrderStatus.PAID);
		}

		@Test
		@DisplayName("FR-011: nunca un segundo intento aprobado")
		void shouldRejectSecondApproved() {
			Order order = placed();
			order.recordPayment(attempt(PaymentAttemptResult.APPROVED));

			assertThatThrownBy(() -> order.recordPayment(attempt(PaymentAttemptResult.APPROVED)))
				.isInstanceOf(OrderTransitionException.class);
			assertThat(order.getPaymentAttempts()).hasSize(1);
		}

		static Stream<OrderStatus> notPending() {
			return Stream.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.DELIVERED, OrderStatus.CANCELLED);
		}

		@ParameterizedTest
		@MethodSource("notPending")
		@DisplayName("FR-011 / FR-016: cualquier intento fuera de PENDING_PAYMENT se rechaza sin registrarse")
		void shouldRejectAttemptOutsidePending(OrderStatus status) {
			Order order = inStatus(status);

			assertThatThrownBy(() -> order.recordPayment(attempt(PaymentAttemptResult.DECLINED)))
				.isInstanceOf(OrderTransitionException.class);
			assertThatThrownBy(() -> order.recordPayment(attempt(PaymentAttemptResult.APPROVED)))
				.isInstanceOf(OrderTransitionException.class);
			assertThat(order.getPaymentAttempts()).isEmpty();
			assertThat(order.getStatus()).isEqualTo(status);
		}

	}

}

package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class OrderPaymentTests {

	private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

	private static final Instant LATER = NOW.plusSeconds(60);

	private static final Instant EVEN_LATER = LATER.plusSeconds(60);

	private static final AdminActor ACTOR = new AdminActor(UUID.randomUUID(), "admin@example.com");

	private static final ShippingAddress ADDRESS = new ShippingAddress("Ana", "Calle 1", null, "Providencia",
			"Metropolitana", "+56911111111");

	private static final Shipment SHIPMENT = Shipment.of(Carrier.CHILEXPRESS, new TrackingNumber("99123456789"), NOW);

	private static Order placed() {
		return Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
				List.of(OrderLine.of(UUID.randomUUID(), "Uno", BigDecimal.valueOf(1500), 2)), BigDecimal.ZERO, NOW);
	}

	private static PaymentAttempt pending(String gatewayRef, String idempotencyKey) {
		return PaymentAttempt.pending(BigDecimal.valueOf(3000), gatewayRef, idempotencyKey, LATER);
	}

	@Test
	@DisplayName("FR-001 / FR-005: startPayment registra intento PENDING en PENDING_PAYMENT y rechaza un segundo PENDING")
	void shouldStartSinglePendingPayment() {
		Order order = placed();
		PaymentAttempt first = pending("sim_1", "gk-1");

		order.startPayment(first);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
		assertThat(order.pendingPayment()).contains(first);
		assertThat(first.getResult()).isEqualTo(PaymentAttemptResult.PENDING);
		assertThat(first.getResolvedAt()).isNull();
		assertThat(first.getGatewayIdempotencyKey()).isEqualTo("gk-1");

		assertThatThrownBy(() -> order.startPayment(pending("sim_2", "gk-2")))
			.isInstanceOf(OrderTransitionException.class);
		assertThat(order.getPaymentAttempts()).containsExactly(first);
	}

	static Stream<OrderStatus> nonPendingStatuses() {
		return Stream.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.DELIVERED, OrderStatus.CANCELLED);
	}

	@ParameterizedTest
	@MethodSource("nonPendingStatuses")
	@DisplayName("FR-006 / data-model §2: startPayment fuera de PENDING_PAYMENT lanza OrderTransitionException")
	void shouldRejectStartPaymentOutsidePending(OrderStatus status) {
		Order order = placed();
		switch (status) {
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
			case PENDING_PAYMENT -> throw new IllegalStateException();
		}

		assertThatThrownBy(() -> order.startPayment(pending("sim_1", "gk-1")))
			.isInstanceOf(OrderTransitionException.class);
		assertThat(order.getPaymentAttempts()).isEmpty();
	}

	@Test
	@DisplayName("FR-004: approvePayment aprueba el intento y pasa la orden a PAID en la misma llamada")
	void shouldApprovePendingPaymentAndMarkPaid() {
		Order order = placed();
		PaymentAttempt attempt = pending("sim_1", "gk-1");
		order.startPayment(attempt);

		order.approvePayment("sim_1", EVEN_LATER);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getUpdatedAt()).isEqualTo(EVEN_LATER);
		assertThat(order.pendingPayment()).isEmpty();
		assertThat(order.approvedPayment()).contains(attempt);
		assertThat(attempt.getResult()).isEqualTo(PaymentAttemptResult.APPROVED);
		assertThat(attempt.getResolvedAt()).isEqualTo(EVEN_LATER);
	}

	@Test
	@DisplayName("FR-003: declinePayment marca DECLINED, deja la orden PENDING_PAYMENT y permite nuevo startPayment")
	void shouldDeclineAndAllowRetry() {
		Order order = placed();
		PaymentAttempt first = pending("sim_1", "gk-1");
		order.startPayment(first);

		order.declinePayment("sim_1", EVEN_LATER);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
		assertThat(first.getResult()).isEqualTo(PaymentAttemptResult.DECLINED);
		assertThat(first.getResolvedAt()).isEqualTo(EVEN_LATER);
		assertThat(order.pendingPayment()).isEmpty();

		PaymentAttempt second = pending("sim_2", "gk-2");
		order.startPayment(second);
		order.approvePayment("sim_2", EVEN_LATER.plusSeconds(10));

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getPaymentAttempts()).containsExactly(first, second);
	}

	@ParameterizedTest
	@EnumSource(CancellationReason.class)
	@DisplayName("FR-009: approveLatePayment sobre orden CANCELLED (EXPIRED, CUSTOMER, ADMIN) aprueba y crea Refund LATE_APPROVAL")
	void shouldApproveLatePaymentOnCancelledOrder(CancellationReason reason) {
		Order order = placed();
		PaymentAttempt attempt = pending("sim_late", "gk-late");
		order.startPayment(attempt);

		if (reason == CancellationReason.ADMIN) {
			order.cancelByAdmin(ACTOR, new StatusNote("Sin stock"), null, LATER.plusSeconds(10));
		}
		else {
			order.cancel(reason, LATER.plusSeconds(10));
		}
		assertThat(order.pendingPayment()).contains(attempt);

		order.approveLatePayment("sim_late", "sim_refund_1", EVEN_LATER);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
		assertThat(order.getCancellationReason()).isEqualTo(reason);
		assertThat(attempt.getResult()).isEqualTo(PaymentAttemptResult.APPROVED);
		assertThat(attempt.getResolvedAt()).isEqualTo(EVEN_LATER);
		assertThat(order.getRefund()).hasValueSatisfying(refund -> {
			assertThat(refund.getReason()).isEqualTo(RefundReason.LATE_APPROVAL);
			assertThat(refund.getAmount()).isEqualTo(order.getTotal());
			assertThat(refund.getGatewayReference()).isEqualTo("sim_refund_1");
			assertThat(refund.getPaymentAttempt()).isSameAs(attempt);
			assertThat(refund.getRefundedAt()).isEqualTo(EVEN_LATER);
		});
	}

	@Test
	@DisplayName("FR-003 / data-model §1: transición sobre intento final lanza PaymentAttemptTransitionException sin cambios")
	void shouldRejectTransitionOnFinalAttempt() {
		Order paidOrder = placed();
		PaymentAttempt approved = pending("sim_app", "gk-1");
		paidOrder.startPayment(approved);
		paidOrder.approvePayment("sim_app", EVEN_LATER);

		assertThatThrownBy(() -> paidOrder.approvePayment("sim_app", EVEN_LATER.plusSeconds(5)))
			.isInstanceOf(PaymentAttemptTransitionException.class);
		assertThatThrownBy(() -> paidOrder.declinePayment("sim_app", EVEN_LATER.plusSeconds(5)))
			.isInstanceOf(PaymentAttemptTransitionException.class);
		assertThat(approved.getResult()).isEqualTo(PaymentAttemptResult.APPROVED);
		assertThat(approved.getResolvedAt()).isEqualTo(EVEN_LATER);

		Order declinedOrder = placed();
		PaymentAttempt declined = pending("sim_dec", "gk-2");
		declinedOrder.startPayment(declined);
		declinedOrder.declinePayment("sim_dec", EVEN_LATER);

		assertThatThrownBy(() -> declinedOrder.approvePayment("sim_dec", EVEN_LATER.plusSeconds(5)))
			.isInstanceOf(PaymentAttemptTransitionException.class);
		assertThatThrownBy(() -> declinedOrder.declinePayment("sim_dec", EVEN_LATER.plusSeconds(5)))
			.isInstanceOf(PaymentAttemptTransitionException.class);
		assertThat(declined.getResult()).isEqualTo(PaymentAttemptResult.DECLINED);
		assertThat(declined.getResolvedAt()).isEqualTo(EVEN_LATER);
	}

	@Test
	@DisplayName("data-model §2: id de pago inexistente lanza IllegalArgumentException")
	void shouldRejectUnknownPaymentId() {
		Order order = placed();
		order.startPayment(pending("sim_1", "gk-1"));

		assertThatThrownBy(() -> order.approvePayment("sim_unknown", EVEN_LATER))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> order.declinePayment("sim_unknown", EVEN_LATER))
			.isInstanceOf(IllegalArgumentException.class);

		order.cancel(CancellationReason.EXPIRED, EVEN_LATER);
		assertThatThrownBy(() -> order.approveLatePayment("sim_unknown", "sim_ref", EVEN_LATER.plusSeconds(1)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("FR-004: nunca dos aprobados")
	void shouldNeverAllowTwoApprovedAttempts() {
		Order order = placed();
		order.startPayment(pending("sim_1", "gk-1"));
		order.approvePayment("sim_1", EVEN_LATER);

		assertThatThrownBy(() -> order.startPayment(pending("sim_2", "gk-2")))
			.isInstanceOf(OrderTransitionException.class);
		assertThat(order.getPaymentAttempts()).hasSize(1);
	}

	@Test
	@DisplayName("H09: requestPayment registra REQUESTED sin referencia externa, completeRequestedPayment pasa a PENDING y OrderDetail oculta REQUESTED")
	void shouldManageRequestedAttemptLifecycleAndHideFromOrderDetail() {
		Order order = placed();
		PaymentAttempt requested = PaymentAttempt.requested(order.getTotal(), "gk-req-1", LATER);

		order.requestPayment(requested);

		assertThat(requested.getResult()).isEqualTo(PaymentAttemptResult.REQUESTED);
		assertThat(requested.getGatewayReference()).isNull();
		assertThat(requested.getResolvedAt()).isNull();
		assertThat(order.activePayment()).contains(requested);
		assertThat(order.pendingPayment()).isEmpty();
		assertThat(order.attemptByGatewayIdempotencyKey("gk-req-1")).contains(requested);
		assertThat(com.mangateca.api.order.application.OrderDetail.of(order).paymentAttempts()).isEmpty();
		assertThatThrownBy(() -> order.requestPayment(PaymentAttempt.requested(order.getTotal(), "gk-req-2", LATER)))
			.isInstanceOf(OrderTransitionException.class);

		order.completeRequestedPayment(requested.getId(), "sim_promoted_1");

		assertThat(requested.getResult()).isEqualTo(PaymentAttemptResult.PENDING);
		assertThat(requested.getGatewayReference()).isEqualTo("sim_promoted_1");
		assertThat(order.pendingPayment()).contains(requested);
		assertThat(com.mangateca.api.order.application.OrderDetail.of(order).paymentAttempts()).hasSize(1);

		PaymentAttempt aborted = PaymentAttempt.requested(order.getTotal(), "gk-abort", LATER);
		Order abortableOrder = placed();
		abortableOrder.requestPayment(aborted);
		abortableOrder.removeRequestedAttempt(aborted.getId());
		assertThat(abortableOrder.activePayment()).isEmpty();
		assertThat(abortableOrder.getPaymentAttempts()).isEmpty();
	}
}

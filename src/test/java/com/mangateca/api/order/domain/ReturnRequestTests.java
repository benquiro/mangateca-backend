package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.catalog.Money;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** FR-025, FR-026, FR-026a-c: transiciones del agregado y cálculo del importe de una solicitud de devolución. */
class ReturnRequestTests {

	private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");

	private static final Instant LATER = NOW.plusSeconds(3600);

	private static final ShippingAddress ADDRESS = new ShippingAddress("Ana", "Calle 1", null, "Providencia",
			"Metropolitana", "+56911111111");

	private static Order order() {
		return Order.place(UUID.randomUUID(), UUID.randomUUID(), "c@example.com", ADDRESS,
				List.of(OrderLine.of(UUID.randomUUID(), "Uno", Money.clp(1050), 2),
						OrderLine.of(UUID.randomUUID(), "Dos", Money.clp(300), 3)),
				Money.clp(500), NOW);
	}

	private static ReturnRequest pending(Order order) {
		return ReturnRequest.request(order, ReturnReason.DAMAGED, "Llegó roto",
				Map.of(order.getLines().get(0).getId(), 1), NOW);
	}

	private static ReturnRequest accepted() {
		ReturnRequest request = pending(order());
		request.decide(true, null, NOW);
		return request;
	}

	@Nested
	class Request {

		@Test
		@DisplayName("importe = Σ precio de la línea × unidades devueltas, sin el envío; nace PENDING con el cliente de la orden")
		void shouldComputeAmountFromFrozenLinePrices() {
			Order order = order();
			Map<UUID, Integer> quantities = Map.of(order.getLines().get(0).getId(), 2, order.getLines().get(1).getId(),
					1);

			ReturnRequest request = ReturnRequest.request(order, ReturnReason.WRONG_ITEM, null, quantities, NOW);

			assertThat(request.getRefundAmount()).isEqualTo(Money.clp(1050 * 2 + 300));
			assertThat(request.getStatus()).isEqualTo(ReturnStatus.PENDING);
			assertThat(request.getOrderId()).isEqualTo(order.getId());
			assertThat(request.getCustomerId()).isEqualTo(order.getCustomerId());
			assertThat(request.quantitiesByOrderLine()).isEqualTo(quantities);
			assertThat(request.getCreatedAt()).isEqualTo(NOW);
			assertThat(request.getRefundGatewayReference()).isNull();
			assertThat(request.getRefundFailureCount()).isZero();
		}

		@Test
		@DisplayName("el comentario se recorta y vacío queda nulo; de 1000 caracteres es válido y de 1001 no")
		void shouldNormalizeComment() {
			Order order = order();
			Map<UUID, Integer> quantities = Map.of(order.getLines().get(0).getId(), 1);

			assertThat(ReturnRequest.request(order, ReturnReason.DAMAGED, "  roto  ", quantities, NOW)
				.getCustomerComment()).isEqualTo("roto");
			assertThat(ReturnRequest.request(order, ReturnReason.DAMAGED, "   ", quantities, NOW)
				.getCustomerComment()).isNull();
			assertThat(ReturnRequest.request(order, ReturnReason.DAMAGED, "x".repeat(1000), quantities, NOW)
				.getCustomerComment()).hasSize(1000);
			assertThatIllegalArgumentException().isThrownBy(
					() -> ReturnRequest.request(order, ReturnReason.DAMAGED, "x".repeat(1001), quantities, NOW));
		}

		@Test
		@DisplayName("sin líneas, cantidad 0, mayor que la comprada o línea ajena → IllegalArgumentException")
		void shouldRejectInvalidLines() {
			Order order = order();
			UUID first = order.getLines().get(0).getId();

			assertThatIllegalArgumentException()
				.isThrownBy(() -> ReturnRequest.request(order, ReturnReason.DAMAGED, null, Map.of(), NOW));
			assertThatIllegalArgumentException()
				.isThrownBy(() -> ReturnRequest.request(order, ReturnReason.DAMAGED, null, Map.of(first, 0), NOW));
			assertThatIllegalArgumentException()
				.isThrownBy(() -> ReturnRequest.request(order, ReturnReason.DAMAGED, null, Map.of(first, 3), NOW));
			assertThatIllegalArgumentException().isThrownBy(
					() -> ReturnRequest.request(order, ReturnReason.DAMAGED, null, Map.of(UUID.randomUUID(), 1), NOW));
		}

	}

	@Nested
	class Decision {

		@Test
		@DisplayName("aceptar desde PENDING la deja esperando la recepción, con el comentario opcional y la fecha")
		void shouldAccept() {
			ReturnRequest request = pending(order());

			request.decide(true, "  Envíalo a la bodega  ", LATER);

			assertThat(request.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
			assertThat(request.getAdminComment()).isEqualTo("Envíalo a la bodega");
			assertThat(request.getDecidedAt()).isEqualTo(LATER);
			assertThat(request.getUpdatedAt()).isEqualTo(LATER);
			assertThat(request.getRefundedAt()).isNull();
		}

		@Test
		@DisplayName("rechazar exige comentario no vacío y deja la solicitud REJECTED, que no ocupa unidades")
		void shouldRejectOnlyWithComment() {
			ReturnRequest withoutComment = pending(order());
			assertThatIllegalArgumentException().isThrownBy(() -> withoutComment.decide(false, null, LATER));
			assertThatIllegalArgumentException().isThrownBy(() -> withoutComment.decide(false, "  ", LATER));
			assertThat(withoutComment.getStatus()).isEqualTo(ReturnStatus.PENDING);
			assertThat(withoutComment.getDecidedAt()).isNull();

			withoutComment.decide(false, "Fuera de garantía", LATER);

			assertThat(withoutComment.getStatus()).isEqualTo(ReturnStatus.REJECTED);
			assertThat(withoutComment.getStatus().commitsUnits()).isFalse();
			assertThat(ReturnStatus.PENDING.commitsUnits()).isTrue();
			assertThat(ReturnStatus.ACCEPTED.commitsUnits()).isTrue();
			assertThat(ReturnStatus.REFUNDED.commitsUnits()).isTrue();
			assertThat(ReturnStatus.REFUND_FAILED.commitsUnits()).isTrue();
		}

		@Test
		@DisplayName("decidir fuera de PENDING → ReturnTransitionException sin cambios")
		void shouldDecideOnlyFromPending() {
			ReturnRequest accepted = accepted();
			ReturnRequest rejected = pending(order());
			rejected.decide(false, "No", NOW);
			ReturnRequest refunded = accepted();
			refunded.markRefunded("sim_1", LATER);

			for (ReturnRequest request : List.of(accepted, rejected, refunded)) {
				ReturnStatus before = request.getStatus();
				assertThatThrownBy(() -> request.decide(true, null, LATER)).isInstanceOf(ReturnTransitionException.class);
				assertThatThrownBy(() -> request.decide(false, "x", LATER)).isInstanceOf(ReturnTransitionException.class);
				assertThat(request.getStatus()).isEqualTo(before);
			}
		}

	}

	@Nested
	class Refund {

		@Test
		@DisplayName("recepción desde ACCEPTED con reembolso OK → REFUNDED con referencia y fechas de recepción y reembolso")
		void shouldRefundFromAccepted() {
			ReturnRequest request = accepted();

			boolean changed = request.markRefunded("sim_abc", LATER);

			assertThat(changed).isTrue();
			assertThat(request.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
			assertThat(request.getRefundGatewayReference()).isEqualTo("sim_abc");
			assertThat(request.getReceivedAt()).isEqualTo(LATER);
			assertThat(request.getRefundedAt()).isEqualTo(LATER);
		}

		@Test
		@DisplayName("recepción con reembolso fallido → REFUND_FAILED (cuenta el fallo, sin referencia); el reintento OK → REFUNDED conservando la primera recepción")
		void shouldFailAndRetry() {
			ReturnRequest request = accepted();

			request.markRefundFailed(LATER);
			request.markRefundFailed(LATER.plusSeconds(60));

			assertThat(request.getStatus()).isEqualTo(ReturnStatus.REFUND_FAILED);
			assertThat(request.getRefundFailureCount()).isEqualTo(2);
			assertThat(request.getRefundGatewayReference()).isNull();
			assertThat(request.getReceivedAt()).isEqualTo(LATER);

			assertThat(request.markRefunded("sim_retry", LATER.plusSeconds(120))).isTrue();

			assertThat(request.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
			assertThat(request.getReceivedAt()).isEqualTo(LATER);
			assertThat(request.getRefundedAt()).isEqualTo(LATER.plusSeconds(120));
		}

		@Test
		@DisplayName("recepción repetida sobre REFUNDED no tiene efecto: ni cambia la referencia ni la fecha")
		void shouldIgnoreRepeatedReceipt() {
			ReturnRequest request = accepted();
			request.markRefunded("sim_1", LATER);

			assertThat(request.markRefunded("sim_other", LATER.plusSeconds(60))).isFalse();

			assertThat(request.getRefundGatewayReference()).isEqualTo("sim_1");
			assertThat(request.getRefundedAt()).isEqualTo(LATER);
			assertThat(request.awaitsRefund()).isFalse();
			assertThatThrownBy(() -> request.markRefundFailed(LATER)).isInstanceOf(ReturnTransitionException.class);
		}

		@Test
		@DisplayName("la recepción desde PENDING o REJECTED → ReturnTransitionException sin cambios")
		void shouldRejectReceiptBeforeAcceptance() {
			ReturnRequest pending = pending(order());
			ReturnRequest rejected = pending(order());
			rejected.decide(false, "No", NOW);

			for (ReturnRequest request : List.of(pending, rejected)) {
				ReturnStatus before = request.getStatus();
				assertThat(request.awaitsRefund()).isFalse();
				assertThatThrownBy(() -> request.markRefunded("sim_1", LATER)).isInstanceOf(ReturnTransitionException.class);
				assertThatThrownBy(() -> request.markRefundFailed(LATER)).isInstanceOf(ReturnTransitionException.class);
				assertThat(request.getStatus()).isEqualTo(before);
				assertThat(request.getRefundedAt()).isNull();
				assertThat(request.getReceivedAt()).isNull();
			}
		}

		@Test
		@DisplayName("referencia en blanco o de más de 64 caracteres → IllegalArgumentException sin cambios")
		void shouldRequireValidReference() {
			ReturnRequest request = accepted();

			assertThatIllegalArgumentException().isThrownBy(() -> request.markRefunded(" ", LATER));
			assertThatIllegalArgumentException().isThrownBy(() -> request.markRefunded("r".repeat(65), LATER));
			assertThat(request.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
		}

		@Test
		@DisplayName("la clave del reembolso es nameUUIDFromBytes(\"return-refund:\" + id): estable entre reintentos y distinta por solicitud")
		void shouldDeriveStableIdempotencyKey() {
			ReturnRequest request = accepted();
			String expected = UUID.nameUUIDFromBytes(("return-refund:" + request.getId()).getBytes(StandardCharsets.UTF_8))
				.toString();

			assertThat(request.refundIdempotencyKey()).isEqualTo(expected);
			request.markRefundFailed(LATER);
			assertThat(request.refundIdempotencyKey()).isEqualTo(expected);
			assertThat(accepted().refundIdempotencyKey()).isNotEqualTo(expected);
		}

	}

}

package com.mangateca.api.order.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.idempotency.IdempotencyKeyInProgressException;
import com.mangateca.api.order.application.idempotency.IdempotencyKeyReusedException;
import com.mangateca.api.order.application.idempotency.IdempotencyStart;
import com.mangateca.api.order.application.idempotency.PaymentFingerprints;
import com.mangateca.api.order.application.idempotency.PaymentIdempotency;
import com.mangateca.api.order.application.payment.OrderPaymentService;
import com.mangateca.api.order.application.payment.PayOrderCommand;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

/** Unitarios de {@link OrderPaymentCoordinator}: idempotencia HTTP, replays y liberación en fallos transitorios. */
class OrderPaymentCoordinatorTests {

	private static final UUID CUSTOMER_ID = UUID.randomUUID();

	private static final UUID ORDER_ID = UUID.randomUUID();

	private static final String KEY = "idem-coord-1";

	private static final String URI_PATH = "/api/v1/orders/" + ORDER_ID + "/payments";

	private OrderPaymentService paymentService;

	private OrderMapper mapper;

	private PaymentFingerprints fingerprints;

	private PaymentIdempotency idempotency;

	private OrderPaymentCoordinator coordinator;

	@BeforeEach
	void setUp() {
		this.paymentService = mock(OrderPaymentService.class);
		this.mapper = mock(OrderMapper.class);
		this.fingerprints = mock(PaymentFingerprints.class);
		this.idempotency = mock(PaymentIdempotency.class);
		this.coordinator = new OrderPaymentCoordinator(this.paymentService, this.mapper, this.fingerprints,
				this.idempotency, JsonMapper.builder().build());
		when(this.fingerprints.fingerprint(ORDER_ID, "tok_visa")).thenReturn(new byte[] { 1, 2, 3 });
	}

	@Test
	@DisplayName("Replay devuelve la respuesta almacenada con header Idempotent-Replayed y no llama al servicio")
	void shouldReplayStoredResponseWithoutCallingService() {
		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any()))
			.thenReturn(new IdempotencyStart.Replay(202, "{\"status\":\"PENDING_PAYMENT\"}"));

		ResponseEntity<String> response = this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
		assertThat(response.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
		assertThat(response.getBody()).isEqualTo("{\"status\":\"PENDING_PAYMENT\"}");
		verifyNoInteractions(this.paymentService);
	}

	@Test
	@DisplayName("Conflicto definitivo (OrderStatusConflictException) queda grabado en idempotency con ProblemDetail")
	void shouldRecordDefinitiveProblemOnStatusConflict() {
		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any())).thenReturn(new IdempotencyStart.Proceed());
		when(this.paymentService.pay(new PayOrderCommand(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY)))
			.thenThrow(new OrderStatusConflictException());

		ResponseEntity<String> response = this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(response.getBody()).contains(URI_PATH);
		verify(this.idempotency).complete(eq(CUSTOMER_ID), eq(KEY), eq(409), any());
	}

	@Test
	@DisplayName("Error transitorio (503) libera la clave idempotente y propaga la excepción")
	void shouldReleaseKeyOnTransientFailure() {
		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any())).thenReturn(new IdempotencyStart.Proceed());
		when(this.paymentService.pay(new PayOrderCommand(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY)))
			.thenThrow(new PaymentGatewayUnavailableException());

		assertThatThrownBy(() -> this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH))
			.isInstanceOf(PaymentGatewayUnavailableException.class);
		verify(this.idempotency).release(CUSTOMER_ID, KEY);
	}

	@Test
	@DisplayName("Mismatch / InProgress lanzan sus excepciones dedicadas")
	void shouldMapMismatchAndInProgress() {
		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any())).thenReturn(new IdempotencyStart.Mismatch());
		assertThatThrownBy(() -> this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH))
			.isInstanceOf(IdempotencyKeyReusedException.class);

		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any())).thenReturn(new IdempotencyStart.InProgress());
		assertThatThrownBy(() -> this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH))
			.isInstanceOf(IdempotencyKeyInProgressException.class);
	}

	@Test
	@DisplayName("Proceed completa en idempotency con 202 cuando el servicio devuelve OrderDetail")
	void shouldCompleteAcceptedOnProceed() {
		OrderDetail detail = mock(OrderDetail.class);
		OrderDetailResponse dto = mock(OrderDetailResponse.class);
		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any())).thenReturn(new IdempotencyStart.Proceed());
		when(this.paymentService.pay(new PayOrderCommand(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY))).thenReturn(detail);
		when(this.mapper.toResponse(detail)).thenReturn(dto);

		ResponseEntity<String> response = this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
		verify(this.idempotency).complete(eq(CUSTOMER_ID), eq(KEY), eq(202), any());
	}

	@Test
	@DisplayName("Proceed(true) propaga recoverRecordedAttempt=true para recuperación H23")
	void shouldPropagateRecoveryFlagWhenTakingOverAbandonedKey() {
		OrderDetail detail = mock(OrderDetail.class);
		OrderDetailResponse dto = mock(OrderDetailResponse.class);
		when(this.idempotency.begin(eq(CUSTOMER_ID), eq(KEY), any())).thenReturn(new IdempotencyStart.Proceed(true));
		when(this.paymentService.pay(new PayOrderCommand(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, true)))
			.thenReturn(detail);
		when(this.mapper.toResponse(detail)).thenReturn(dto);

		ResponseEntity<String> response = this.coordinator.pay(CUSTOMER_ID, ORDER_ID, "tok_visa", KEY, URI_PATH);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
		verify(this.idempotency).complete(eq(CUSTOMER_ID), eq(KEY), eq(202), any());
	}

}

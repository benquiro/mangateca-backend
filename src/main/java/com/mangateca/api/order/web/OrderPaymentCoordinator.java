package com.mangateca.api.order.web;

import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.idempotency.IdempotencyKeyInProgressException;
import com.mangateca.api.order.application.idempotency.IdempotencyKeyReusedException;
import com.mangateca.api.order.application.idempotency.IdempotencyStart;
import com.mangateca.api.order.application.idempotency.PaymentFingerprints;
import com.mangateca.api.order.application.idempotency.PaymentIdempotency;
import com.mangateca.api.order.application.payment.OrderPaymentService;
import com.mangateca.api.order.application.payment.PayOrderCommand;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;
import tools.jackson.databind.json.JsonMapper;

/** Orquesta la idempotencia HTTP del endpoint de cobro sin acoplar esa lógica al controlador web (H09). */
@Component
class OrderPaymentCoordinator {

	private final OrderPaymentService paymentService;

	private final OrderMapper mapper;

	private final PaymentFingerprints fingerprints;

	private final PaymentIdempotency idempotency;

	private final JsonMapper jsonMapper;

	OrderPaymentCoordinator(OrderPaymentService paymentService, OrderMapper mapper, PaymentFingerprints fingerprints,
			PaymentIdempotency idempotency, JsonMapper jsonMapper) {
		this.paymentService = paymentService;
		this.mapper = mapper;
		this.fingerprints = fingerprints;
		this.idempotency = idempotency;
		this.jsonMapper = jsonMapper;
	}

	ResponseEntity<String> pay(UUID customerId, UUID orderId, String paymentToken, String idempotencyKey,
			String requestUri) {
		byte[] fingerprint = this.fingerprints.fingerprint(orderId, paymentToken);
		IdempotencyStart start = this.idempotency.begin(customerId, idempotencyKey, fingerprint);
		return switch (start) {
			case IdempotencyStart.Replay(int status, String body) -> ResponseEntity.status(status)
				.contentType(HttpStatus.valueOf(status).is2xxSuccessful() ? MediaType.APPLICATION_JSON
						: MediaType.APPLICATION_PROBLEM_JSON)
				.header("Idempotent-Replayed", "true")
				.body(body);
			case IdempotencyStart.Mismatch() -> throw new IdempotencyKeyReusedException();
			case IdempotencyStart.InProgress() -> throw new IdempotencyKeyInProgressException();
			case IdempotencyStart.Proceed(boolean recoverAbandoned) ->
				executePay(customerId, orderId, paymentToken, idempotencyKey, requestUri, recoverAbandoned);
		};
	}

	private ResponseEntity<String> executePay(UUID customerId, UUID orderId, String paymentToken, String idempotencyKey,
			String requestUri, boolean recoverAbandoned) {
		try {
			OrderDetailResponse detail = this.mapper.toResponse(this.paymentService
				.pay(new PayOrderCommand(customerId, orderId, paymentToken, idempotencyKey, recoverAbandoned)));
			String body = this.jsonMapper.writeValueAsString(detail);
			this.idempotency.complete(customerId, idempotencyKey, HttpStatus.ACCEPTED.value(), body);
			return ResponseEntity.status(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(body);
		}
		catch (OrderNotFoundException | OrderStatusConflictException ex) {
			return recordDefinitiveProblem(customerId, idempotencyKey, requestUri, ex);
		}
		catch (RuntimeException | Error ex) {
			this.idempotency.release(customerId, idempotencyKey);
			throw ex;
		}
	}

	private ResponseEntity<String> recordDefinitiveProblem(UUID customerId, String idempotencyKey, String requestUri,
			ErrorResponseException ex) {
		ProblemDetail problem = ex.getBody();
		int status = ex.getStatusCode().value();
		if (problem.getTitle() == null) {
			HttpStatus resolved = HttpStatus.resolve(status);
			if (resolved != null) {
				problem.setTitle(resolved.getReasonPhrase());
			}
		}
		if (problem.getInstance() == null) {
			problem.setInstance(URI.create(requestUri));
		}
		String body = this.jsonMapper.writeValueAsString(problem);
		this.idempotency.complete(customerId, idempotencyKey, status, body);
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
	}

}

package com.mangateca.api.order.web;

import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.application.payment.PaymentNotificationService;
import com.mangateca.api.order.domain.NotificationOutcome;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Validator;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Webhook de notificaciones de la pasarela (US1, US3, FR-021…FR-028, research R4). Verifica siempre la firma HMAC
 * antes de analizar o validar el cuerpo para que una petición sin firma válida responda {@code 401} aunque el cuerpo
 * esté malformado.
 */
@RestController
@RequestMapping("/api/v1/webhooks/payments")
@Tag(name = "Orders")
public class PaymentWebhookController {

	private static final int MAX_ID_LENGTH = 64;

	private static final Logger log = LoggerFactory.getLogger(PaymentWebhookController.class);

	private final WebhookSignatureVerifier signatureVerifier;

	private final PaymentNotificationService notificationService;

	private final JsonMapper jsonMapper;

	private final Validator validator;

	private final OrderMetrics metrics;

	public PaymentWebhookController(WebhookSignatureVerifier signatureVerifier,
			PaymentNotificationService notificationService, JsonMapper jsonMapper, Validator validator,
			OrderMetrics metrics) {
		this.signatureVerifier = signatureVerifier;
		this.notificationService = notificationService;
		this.jsonMapper = jsonMapper;
		this.validator = validator;
		this.metrics = metrics;
	}

	@PostMapping
	@SecurityRequirements
	@Operation(operationId = "receivePaymentNotification", summary = "Recibe una notificación de la pasarela sobre un pago",
			description = "Sin token de usuario: se autentica solo con la firma de la pasarela. `x-signature` tiene el formato `ts=<epoch ms>,v1=<hex>`, donde `v1 = HMAC-SHA256(secreto, \"id:<data.id>;request-id:<x-request-id>;ts:<ts>;\")`. La notificación solo identifica el pago: la API consulta su estado a la pasarela. Procesar la misma notificación varias veces, o en cualquier orden, deja la orden igual.")
	@ApiResponse(responseCode = "200", description = "Procesada: aplicada, duplicada (sin cambios) o pago desconocido. Sin cuerpo.")
	@ApiResponse(responseCode = "400",
			description = "Firma válida pero contenido malformado o data.id del cuerpo distinto del parámetro.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401",
			description = "Sin firma, firma incorrecta o marca de tiempo con más de 5 minutos de diferencia.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "503",
			description = "La pasarela no respondió al consultar el pago; sin cambios. La pasarela reenvía.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ResponseEntity<Void> receive(
			@Parameter(description = "Id del pago en la pasarela; es el valor firmado.", required = true,
					schema = @Schema(maxLength = 64)) @RequestParam(name = "data.id", required = false) @Nullable String dataId,
			@Parameter(schema = @Schema(allowableValues = "payment")) @RequestParam(name = "type",
					required = false) @Nullable String queryType,
			@Parameter(required = true, example = "ts=1763125200000,v1=5f2c…") @RequestHeader(name = "x-signature",
					required = false) @Nullable String signatureHeader,
			@Parameter(required = true, schema = @Schema(maxLength = 64)) @RequestHeader(name = "x-request-id",
					required = false) @Nullable String requestId,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = "application/json",
							schema = @Schema(implementation = PaymentNotificationRequest.class))) @RequestBody(
									required = false) @Nullable String rawBody) {
		if (!this.signatureVerifier.verify(signatureHeader, requestId, dataId)) {
			this.metrics.invalidNotificationSignature();
			log.warn("Notificación de pago rechazada por firma inválida (requestIdPresent={})",
					requestId != null && !requestId.isBlank());
			throw new ErrorResponseException(HttpStatus.UNAUTHORIZED);
		}
		String verifiedDataId = Objects.requireNonNull(dataId);
		String verifiedRequestId = Objects.requireNonNull(requestId);
		if (verifiedDataId.length() > MAX_ID_LENGTH || verifiedRequestId.length() > MAX_ID_LENGTH) {
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
		}
		if (queryType != null && !"payment".equals(queryType)) {
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
		}
		if (rawBody == null || rawBody.isBlank()) {
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
		}
		PaymentNotificationRequest payload = parseAndValidate(rawBody);
		if (!verifiedDataId.equals(Objects.requireNonNull(payload.data()).id())) {
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
		}
		NotificationOutcome outcome = this.notificationService.process(verifiedRequestId, verifiedDataId);
		log.info("payment notification requestId={} paymentId={} outcome={}", verifiedRequestId, verifiedDataId,
				outcome);
		return ResponseEntity.ok().build();
	}

	private PaymentNotificationRequest parseAndValidate(String rawBody) {
		PaymentNotificationRequest parsed;
		try {
			parsed = this.jsonMapper.readValue(rawBody, PaymentNotificationRequest.class);
		}
		catch (JacksonException ex) {
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
		}
		if (parsed == null || !this.validator.validate(parsed).isEmpty()) {
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
		}
		return parsed;
	}

}

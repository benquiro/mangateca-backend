package com.mangateca.api.newsletter.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mangateca.api.newsletter.application.NewsletterLinkInvalidProblem;
import com.mangateca.api.newsletter.application.NewsletterService;

/**
 * Rutas anónimas del boletín (feature 034, US9, research R14). Ninguna respuesta revela si un correo está suscrito:
 * suscribir siempre responde 202, darse de baja siempre 204 y un enlace inválido siempre el mismo 404.
 */
@RestController
@Tag(name = "Newsletter",
		description = "Boletín con doble confirmación, sin sesión: suscribirse, confirmar con el enlace del correo y darse de baja. Ninguna respuesta revela si un correo está suscrito. Límite: 5 peticiones por hora desde la misma IP, compartido por las tres operaciones.")
public class NewsletterController {

	private final NewsletterService service;

	public NewsletterController(NewsletterService service) {
		this.service = service;
	}

	@PostMapping("/api/v1/newsletter-subscriptions")
	@SecurityRequirements
	@ResponseStatus(HttpStatus.ACCEPTED)
	@Operation(operationId = "subscribeNewsletter", summary = "Suscribirse al boletín (US9)",
			description = "Responde siempre 202 sin cuerpo, sea el correo nuevo, pendiente o ya confirmado. Un correo nuevo o pendiente recibe un correo con el enlace de confirmación (válido 7 días) y el de baja; un reenvío invalida los enlaces anteriores. Máximo 3 correos por dirección y día (el resto se descarta en silencio). Límite: 5 peticiones por hora desde la misma IP, compartido con la confirmación y la baja.")
	@ApiResponse(responseCode = "202", description = "Solicitud aceptada; puede llegar un correo de confirmación")
	@ApiResponse(responseCode = "400", description = "Correo mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Demasiadas peticiones; cabecera `Retry-After`",
			headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void subscribe(@Valid @RequestBody SubscribeRequest request) {
		this.service.subscribe(request.email());
	}

	@PostMapping("/api/v1/newsletter-subscription-confirmations")
	@SecurityRequirements
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "confirmNewsletterSubscription", summary = "Confirmar la suscripción al boletín (US9)",
			description = "Confirma con la credencial del enlace del correo. Una credencial inexistente, ya usada o vencida (más de 7 días) responde el mismo 404 `newsletter-link-invalid`; una pendiente vencida se borra.")
	@ApiResponse(responseCode = "204", description = "Suscripción confirmada")
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Enlace inválido, ya usado o vencido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Demasiadas peticiones; cabecera `Retry-After`",
			headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void confirm(@Valid @RequestBody NewsletterTokenRequest request) {
		if (!this.service.confirm(request.token())) {
			throw new NewsletterLinkInvalidProblem();
		}
	}

	@PostMapping("/api/v1/newsletter-unsubscriptions")
	@SecurityRequirements
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "unsubscribeNewsletter", summary = "Darse de baja del boletín (US9)",
			description = "Responde siempre 204, coincida o no la credencial. Si coincide, la suscripción pasa a `UNSUBSCRIBED` y se borran el correo y las credenciales; repetir la baja no cambia nada.")
	@ApiResponse(responseCode = "204", description = "Baja registrada (o credencial desconocida)")
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Demasiadas peticiones; cabecera `Retry-After`",
			headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void unsubscribe(@Valid @RequestBody NewsletterTokenRequest request) {
		this.service.unsubscribe(request.token());
	}

}

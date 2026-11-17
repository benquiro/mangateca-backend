package com.mangateca.api.newsletter.web;

import com.mangateca.api.newsletter.application.NewsletterAdminService;
import com.mangateca.api.newsletter.domain.NewsletterSubscription;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.beans.PropertyEditorSupport;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Administración del boletín (puntos 15–18). Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/newsletter-subscriptions")
@Tag(name = "Admin Newsletter")
public class AdminNewsletterController {

	private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

	private final NewsletterAdminService service;

	private final NewsletterMapper mapper;

	public AdminNewsletterController(NewsletterAdminService service, NewsletterMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@InitBinder
	void initBinder(WebDataBinder binder) {
		binder.registerCustomEditor(NewsletterAdminStatus.class, new PropertyEditorSupport() {
			@Override
			public void setAsText(@Nullable String text) {
				if (text == null || text.isBlank()) {
					setValue(null);
					return;
				}
				if ("CONFIRMED".equals(text)) {
					setValue(NewsletterAdminStatus.ACTIVE);
					return;
				}
				setValue(NewsletterAdminStatus.valueOf(text));
			}
		});
	}

	@GetMapping
	@Operation(operationId = "listNewsletterSubscriptions", summary = "Listar las suscripciones del boletín (US9)",
			description = "Permite filtrar opcionalmente por `status` (`PENDING`, `ACTIVE`, `UNSUBSCRIBED`) y subcadena de correo `q`. Orden descendente por fecha relevante. `size` máximo 100; fuera de rango responde 400.")
	@ApiResponse(responseCode = "200", description = "Página de suscripciones")
	@ApiResponse(responseCode = "400", description = "Filtros o paginación inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<NewsletterSubscriptionResponse> list(
			@RequestParam(required = false) @Nullable NewsletterAdminStatus status,
			@RequestParam(required = false) @Size(max = 254,
					message = "q no puede superar 254 caracteres") @Nullable String q,
			@Valid @ModelAttribute PageParams paging) {
		return PageResponse.from(this.service.list(status == null ? null : status.toDomainStatus(), q,
				paging.toPageRequest()).map(this.mapper::toResponse));
	}

	@GetMapping("/summary")
	@Operation(operationId = "getNewsletterSummary", summary = "Resumen de suscripciones al boletín",
			description = "Devuelve los suscriptores activos totales, las altas confirmadas de los últimos 30 días y las bajas de los últimos 30 días.")
	@ApiResponse(responseCode = "200", description = "Resumen del boletín")
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public NewsletterSummaryResponse summary() {
		return this.mapper.toResponse(this.service.summary());
	}

	@GetMapping(value = "/export", produces = "text/csv")
	@Operation(operationId = "exportActiveNewsletterSubscriptions",
			summary = "Exportar suscriptores activos en CSV",
			description = "Descarga un archivo CSV UTF-8 con todos los suscriptores activos (`email`, `confirmedAt`, `createdAt`).")
	@ApiResponse(responseCode = "200", description = "Archivo CSV con suscriptores activos",
			content = @Content(mediaType = "text/csv", schema = @Schema(type = "string")))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ResponseEntity<byte[]> exportActive() {
		List<NewsletterSubscription> active = this.service.exportActive();
		StringBuilder csv = new StringBuilder("email,confirmedAt,createdAt\r\n");
		for (NewsletterSubscription subscription : active) {
			csv.append(csvCell(subscription.getEmail()))
				.append(',')
				.append(csvCell(subscription.getConfirmedAt() == null ? null : subscription.getConfirmedAt().toString()))
				.append(',')
				.append(csvCell(subscription.getCreatedAt().toString()))
				.append("\r\n");
		}
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(TEXT_CSV_UTF8);
		headers.setContentDisposition(
				ContentDisposition.attachment().filename("newsletter-subscriptions.csv").build());
		return ResponseEntity.ok().headers(headers).body(csv.toString().getBytes(StandardCharsets.UTF_8));
	}

	private static String csvCell(@Nullable String value) {
		if (value == null) {
			return "";
		}
		String safe = value;
		if (!safe.isEmpty()) {
			char first = safe.charAt(0);
			if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
				safe = "'" + safe;
			}
		}
		boolean needsQuotes = safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0
				|| safe.indexOf('\r') >= 0;
		if (!needsQuotes) {
			return safe;
		}
		return "\"" + safe.replace("\"", "\"\"") + "\"";
	}

}

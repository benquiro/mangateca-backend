package com.mangateca.api.audit.web;

import com.mangateca.api.audit.application.AdminAuditQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Consulta de la auditoría administrativa (feature 019). Solo lectura: no expone ninguna operación
 * de escritura (FR-009). Rol ADMIN por URL y por {@code @PreAuthorize} del servicio.
 */
@RestController
@RequestMapping("/api/v1/admin/audit-entries")
@Tag(name = "Admin Audit")
public class AdminAuditController {

  private final AdminAuditQueryService service;
  private final AdminAuditEntryMapper mapper;

  public AdminAuditController(AdminAuditQueryService service, AdminAuditEntryMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  @GetMapping
  @Operation(
      operationId = "adminListAuditEntries",
      summary = "Listar y filtrar entradas de auditoría",
      description =
          "Filtros opcionales y combinables (todos deben cumplirse). Orden fijo: `occurredAt`"
              + " descendente y, a igual instante, `id` descendente. Un filtro sin coincidencias"
              + " devuelve una página vacía.")
  @ApiResponse(responseCode = "200", description = "Página de entradas.")
  @ApiResponse(
      responseCode = "400",
      description = "Parámetro inválido o filtro incoherente",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "401",
      description = "Sin token o token inválido",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "403",
      description = "El usuario no es administrador",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  public PageResponse<AdminAuditEntryResponse> list(
      @Valid @ModelAttribute AuditEntrySearchParams search,
      @Valid @ModelAttribute PageParams paging) {
    return PageResponse.from(
        service.listViews(search.toFilter(), paging.page(), paging.size()).map(mapper::toResponse));
  }
}

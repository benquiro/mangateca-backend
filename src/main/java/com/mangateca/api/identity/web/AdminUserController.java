package com.mangateca.api.identity.web;

import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.identity.UserActivityCounter.Metric;
import com.mangateca.api.identity.application.admin.ManagedUser;
import com.mangateca.api.identity.application.admin.UserActivityService;
import com.mangateca.api.identity.application.admin.UserAdministrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Administracion de cuentas (feature 010). Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/users")
@Tag(name = "Admin Users")
public class AdminUserController {

  private final UserAdministrationService service;
  private final AdminUserMapper mapper;
  private final AccountEmails accountEmails;
  private final UserActivityService activity;

  public AdminUserController(
      UserAdministrationService service,
      AdminUserMapper mapper,
      AccountEmails accountEmails,
      UserActivityService activity) {
    this.service = service;
    this.mapper = mapper;
    this.accountEmails = accountEmails;
    this.activity = activity;
  }

  @GetMapping("/summary")
  @Operation(
      operationId = "adminUsersSummary",
      summary = "Resumen de cuentas: total y administradoras",
      description = "Cuenta todas las cuentas y las de rol ADMIN, sin importar su estado.")
  @ApiResponse(responseCode = "200", description = "Resumen de cuentas.")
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
  public AdminUserSummaryResponse summary() {
    UserAdministrationService.AccountsSummary summary = service.summary();
    return new AdminUserSummaryResponse(summary.totalAccounts(), summary.adminCount());
  }

  @GetMapping
  @Operation(
      operationId = "adminListUsers",
      summary = "Listar y filtrar cuentas (US1)",
      description =
          "Filtros combinables (todos deben cumplirse). Orden: de la más reciente a la más antigua."
              + " `q` se recorta; vacío no filtra; busca contenido en correo o nombre visible sin"
              + " distinguir mayúsculas. `size` mayor que 100 se recorta a 100.")
  @ApiResponse(responseCode = "200", description = "Página de cuentas.")
  @ApiResponse(
      responseCode = "400",
      description = "Filtro o paginación inválidos",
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
  public PageResponse<AdminUserResponse> list(
      @Valid @ModelAttribute AdminUserSearchParams search,
      @Valid @ModelAttribute AdminUserPageParams paging) {
    return PageResponse.from(
        service
            .list(search.role(), search.status(), search.q(), paging.toPageRequest())
            .map(mapper::toResponse));
  }

  @GetMapping("/{userId}")
  @Operation(operationId = "adminGetUser", summary = "Detalle de una cuenta (US1)")
  @ApiResponse(responseCode = "200", description = "Detalle de la cuenta.")
  @ApiResponse(
      responseCode = "400",
      description = "userId mal formado",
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
  @ApiResponse(
      responseCode = "404",
      description = "La cuenta no existe",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  public AdminUserDetailResponse get(@PathVariable UUID userId) {
    return detail(service.get(userId));
  }

  @PutMapping("/{userId}/status")
  @Operation(
      operationId = "adminChangeUserStatus",
      summary = "Bloquear o desbloquear una cuenta (US2)",
      description =
          "Orden de comprobación: cuerpo (400) -> cuenta propia (409 `self-administration`) -> actor"
              + " aún administrador habilitado (403) -> cuenta (404) -> último administrador"
              + " habilitado (409 `last-admin`) -> efecto. `BLOCKED` sobre una cuenta habilitada la"
              + " deshabilita, revoca todas sus sesiones de renovación e invalida sus tokens de"
              + " acceso. `ENABLED` la habilita y reinicia el contador de fallos y el bloqueo"
              + " temporal de la cuenta (`temporarilyLocked`); no levanta el límite de intentos del"
              + " login por origen (429 con `Retry-After`), que expira solo, ni recupera sesiones."
              + " Mismo estado => 200 sin cambios.")
  @ApiResponse(responseCode = "200", description = "Estado vigente de la cuenta.")
  @ApiResponse(
      responseCode = "400",
      description = "Cuerpo o userId inválidos",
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
      description = "El usuario no es administrador habilitado",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      description = "La cuenta no existe",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "409",
      description = "self-administration o last-admin; nada cambia",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  public AdminUserDetailResponse changeStatus(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID userId,
      @Valid @RequestBody AdminUserStatusRequest request) {
    UUID actorId = CurrentUser.id(jwt);
    return detail(service.changeStatus(actorId, actorEmail(actorId), userId, request.target()));
  }

  @PutMapping("/{userId}/role")
  @Operation(
      operationId = "adminChangeUserRole",
      summary = "Cambiar el rol de una cuenta (US3)",
      description =
          "Mismo orden de comprobación que `status`. Un rol distinto del actual se asigna, revoca"
              + " todas las sesiones de renovación e invalida los tokens de acceso; el nuevo rol"
              + " rige desde el próximo inicio de sesión. Mismo rol => 200 sin cambios y sesiones"
              + " conservadas. No altera el estado de bloqueo.")
  @ApiResponse(responseCode = "200", description = "Rol vigente de la cuenta.")
  @ApiResponse(
      responseCode = "400",
      description = "Cuerpo o userId inválidos",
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
      description = "El usuario no es administrador habilitado",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      description = "La cuenta no existe",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "409",
      description = "self-administration o last-admin; nada cambia",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(implementation = ProblemDetail.class)))
  public AdminUserDetailResponse changeRole(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID userId,
      @Valid @RequestBody AdminUserRoleRequest request) {
    UUID actorId = CurrentUser.id(jwt);
    return detail(service.changeRole(actorId, actorEmail(actorId), userId, request.target()));
  }

  private AdminUserDetailResponse detail(ManagedUser user) {
    return mapper.toDetailResponse(
        user,
        activity.count(user.id(), Metric.ORDERS),
        activity.count(user.id(), Metric.REVIEWS));
  }

  private String actorEmail(UUID actorId) {
    return accountEmails.findEnabledEmailById(actorId).orElseThrow(IdentityAdminTokenException::new);
  }
}

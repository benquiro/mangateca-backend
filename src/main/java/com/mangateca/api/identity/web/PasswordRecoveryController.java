package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.password.PasswordRecoveryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Recuperación de contraseña sin sesión: solicitud del enlace y restablecimiento con el token. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
public class PasswordRecoveryController {

  private final PasswordRecoveryService recoveryService;

  public PasswordRecoveryController(PasswordRecoveryService recoveryService) {
    this.recoveryService = recoveryService;
  }

  @SecurityRequirements
  @Operation(
      operationId = "requestPasswordRecovery",
      summary = "Solicitar la recuperación de contraseña",
      description =
          "Operación pública. Si el correo pertenece a una cuenta habilitada se envía un enlace de"
              + " restablecimiento válido 30 minutos y de un solo uso. La respuesta es siempre la"
              + " misma, exista o no la cuenta, y no lleva cuerpo. Como máximo 3 enlaces por cuenta"
              + " y hora; además cuenta contra el límite por origen (429).",
      responses = {
        @ApiResponse(
            responseCode = "202",
            description = "Solicitud aceptada, exista o no la cuenta. Sin cuerpo."),
        @ApiResponse(
            responseCode = "400",
            description = "Correo ausente, vacío, con formato inválido o campos no permitidos.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "429",
            description = "Demasiadas solicitudes desde el mismo origen.",
            headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PostMapping("/password-recovery-requests")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public void requestPasswordRecovery(@Valid @RequestBody PasswordRecoveryRequest request) {
    recoveryService.request(Objects.requireNonNull(request.email()));
  }

  @SecurityRequirements
  @Operation(
      operationId = "resetPassword",
      summary = "Restablecer la contraseña con el token de recuperación",
      description =
          "Operación pública. Con un token vigente fija la contraseña nueva, consume el token, cierra"
              + " todas las sesiones de la cuenta y envía un aviso de contraseña cambiada. No devuelve"
              + " tokens ni cookies: hay que iniciar sesión después. Cualquier fallo del token"
              + " (desconocido, malformado, expirado, usado, invalidado o cuenta bloqueada por un"
              + " administrador) produce el mismo error `invalid-recovery-token`.",
      responses = {
        @ApiResponse(responseCode = "204", description = "Contraseña restablecida. Sin cuerpo."),
        @ApiResponse(
            responseCode = "400",
            description =
                "Token inválido (tipo `invalid-recovery-token`), contraseña fuera de política o"
                    + " campos no permitidos.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "429",
            description = "Demasiadas peticiones desde el mismo origen.",
            headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PostMapping("/password-resets")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void resetPassword(@Valid @RequestBody PasswordResetRequest request) {
    recoveryService.reset(
        Objects.requireNonNull(request.token()), Objects.requireNonNull(request.newPassword()));
  }
}

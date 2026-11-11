package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.PasswordChangeService;
import com.mangateca.api.identity.application.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Perfil propio del usuario autenticado; la identidad sale solo del {@code sub} del token. */
@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "Profile", description = "Datos personales, direcciones y contraseña del usuario")
public class ProfileController {

  private final ProfileService profileService;
  private final ProfileMapper profileMapper;
  private final PasswordChangeService passwordChangeService;

  public ProfileController(
      ProfileService profileService,
      ProfileMapper profileMapper,
      PasswordChangeService passwordChangeService) {
    this.profileService = profileService;
    this.profileMapper = profileMapper;
    this.passwordChangeService = passwordChangeService;
  }

  @Operation(
      summary = "Consultar el perfil propio",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Perfil sin datos sensibles.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = ProfileResponse.class))),
        @ApiResponse(
            responseCode = "401",
            description =
                "Sin token, token inválido o usuario inexistente o deshabilitado"
                    + " (WWW-Authenticate: Bearer).",
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @GetMapping
  public ProfileResponse get(@AuthenticationPrincipal @Nullable Jwt jwt) {
    return profileMapper.toResponse(profileService.get(CurrentUser.id(jwt)));
  }

  @Operation(
      summary = "Actualizar datos personales (parcial)",
      description =
          "Campo ausente o null se conserva. `phone` vacío elimina el teléfono. Enviar `email`,"
              + " `role` o `enabled` con cualquier valor no nulo produce 400 sin aplicar cambios.",
      security = @SecurityRequirement(name = "bearerAuth"),
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = UpdateProfileRequest.class),
                      examples = {
                        @ExampleObject(
                            name = "both",
                            value = "{\"displayName\":\"Ana Pérez\",\"phone\":\"+56912345678\"}"),
                        @ExampleObject(name = "removePhone", value = "{\"phone\":\"\"}")
                      })),
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Perfil actualizado (o sin cambios).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = ProfileResponse.class))),
        @ApiResponse(
            responseCode = "400",
            description = "Validación fallida, con un elemento en `errors` por campo.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description =
                "Sin token, token inválido o usuario inexistente o deshabilitado"
                    + " (WWW-Authenticate: Bearer).",
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  public ProfileResponse update(
      @AuthenticationPrincipal @Nullable Jwt jwt,
      @Valid @RequestBody UpdateProfileRequest request) {
    return profileMapper.toResponse(
        profileService.update(CurrentUser.id(jwt), request.displayName(), request.phoneChange()));
  }

  @Operation(
      summary = "Cambiar la contraseña",
      description =
          "Revoca todas las sesiones de renovación del usuario, incluida la actual. El token de"
              + " acceso vigente sigue siendo válido hasta expirar (máx. 15 min).",
      security = @SecurityRequirement(name = "bearerAuth"),
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = ChangePasswordRequest.class))),
      responses = {
        @ApiResponse(responseCode = "204", description = "Contraseña cambiada."),
        @ApiResponse(
            responseCode = "400",
            description =
                "Validación (política 8-64 caracteres, campos vacíos), `same-password` (con"
                    + " errors[].field = newPassword) o `invalid-current-password` (suma al"
                    + " contador de bloqueo).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples =
                        @ExampleObject(
                            name = "invalidCurrent",
                            value =
                                "{\"type\":\"urn:mangateca:problem:invalid-current-password\","
                                    + "\"title\":\"Bad Request\",\"status\":400,"
                                    + "\"detail\":\"La contraseña actual es incorrecta.\","
                                    + "\"instance\":\"/api/v1/users/me/password\"}"))),
        @ApiResponse(
            responseCode = "401",
            description =
                "Sin token, token inválido o usuario inexistente o deshabilitado"
                    + " (WWW-Authenticate: Bearer).",
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "429",
            description = "Cuenta bloqueada temporalmente; no se evalúa la contraseña.",
            headers =
                @Header(
                    name = HttpHeaders.RETRY_AFTER,
                    description = "Segundos hasta el desbloqueo.",
                    schema = @Schema(type = "integer", minimum = "1")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples =
                        @ExampleObject(
                            name = "locked",
                            value =
                                "{\"type\":\"urn:mangateca:problem:account-locked\","
                                    + "\"title\":\"Too Many Requests\",\"status\":429,"
                                    + "\"detail\":\"La cuenta está bloqueada temporalmente.\","
                                    + "\"instance\":\"/api/v1/users/me/password\"}")))
      })
  @PutMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void changePassword(
      @AuthenticationPrincipal @Nullable Jwt jwt,
      @Valid @RequestBody ChangePasswordRequest request) {
    passwordChangeService.change(
        CurrentUser.id(jwt),
        Objects.requireNonNull(request.currentPassword()),
        Objects.requireNonNull(request.newPassword()));
  }
}

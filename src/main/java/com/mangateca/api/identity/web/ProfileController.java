package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import com.mangateca.api.identity.application.password.PasswordChangeService;
import com.mangateca.api.identity.application.profile.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Perfil propio del usuario autenticado; la identidad sale solo del {@code sub} del token. */
@RestController
@RequestMapping("/api/v1/users/me")
@Tag(
    name = "Profile",
    description =
        "Perfil propio del usuario autenticado: consulta y edición parcial de sus datos"
            + " personales y cambio de contraseña. Las usan los roles `CUSTOMER` y `ADMIN`; la"
            + " cuenta siempre se identifica por el token de acceso, nunca por un identificador"
            + " en la ruta.")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
@SecurityRequirement(name = "bearerAuth", scopes = "ADMIN")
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
      operationId = "getMyProfile",
      summary = "Consultar el perfil propio",
      description =
          "Devuelve los datos personales de la cuenta autenticada: id, correo, nombre, teléfono"
              + " (`null` si no tiene) y rol. La usan los roles `CUSTOMER` y `ADMIN`. Solo lectura;"
              + " nunca incluye la contraseña ni otros datos sensibles.",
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
      operationId = "updateMyProfile",
      summary = "Actualizar datos personales (parcial)",
      description =
          "Actualiza el nombre y el teléfono de la cuenta autenticada (roles `CUSTOMER` y"
              + " `ADMIN`). Campo ausente o null se conserva. `phone` vacío elimina el teléfono."
              + " Enviar `email`, `role` o `enabled` con cualquier valor no nulo produce 400 sin"
              + " aplicar cambios. Devuelve el perfil resultante.",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = UpdateProfileRequest.class))),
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
          "Cambia la contraseña de la cuenta autenticada (roles `CUSTOMER` y `ADMIN`); exige la"
              + " contraseña actual y que la nueva sea distinta. Revoca de inmediato todos los"
              + " tokens de acceso previos y todas las sesiones de renovación del usuario, y"
              + " devuelve un nuevo token de acceso para la sesión actual sin emitir cookie de"
              + " renovación. Una contraseña actual incorrecta suma al contador de bloqueo de la"
              + " cuenta.",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = ChangePasswordRequest.class))),
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Contraseña cambiada; incluye nuevo token de acceso Bearer.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = TokenResponse.class))),
        @ApiResponse(
            responseCode = "400",
            description =
                "Validación (política 8-64 caracteres, campos vacíos), `same-password` (con"
                    + " errors[].field = newPassword) o `invalid-current-password` (suma al"
                    + " contador de bloqueo).",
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
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PutMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
  public TokenResponse changePassword(
      @AuthenticationPrincipal @Nullable Jwt jwt,
      @Valid @RequestBody ChangePasswordRequest request) {
    AccessTokenIssuer.IssuedAccessToken issued =
        passwordChangeService.change(
            CurrentUser.id(jwt),
            Objects.requireNonNull(request.currentPassword()),
            Objects.requireNonNull(request.newPassword()));
    return new TokenResponse(issued.value(), "Bearer", issued.expiresIn());
  }
}

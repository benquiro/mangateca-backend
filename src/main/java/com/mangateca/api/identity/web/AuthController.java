package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.auth.AuthenticationService;
import com.mangateca.api.identity.application.auth.InvalidRefreshTokenException;
import com.mangateca.api.identity.application.auth.IssuedTokens;
import com.mangateca.api.identity.application.auth.RefreshTokenService;
import com.mangateca.api.identity.domain.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints públicos de autenticación. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(
    name = "Auth",
    description =
        "Registro de cuentas, inicio y cierre de sesión, renovación del token de acceso e identidad"
            + " de la cuenta autenticada. Casi todas las operaciones son públicas; solo `me`"
            + " exige un token de acceso. El token de acceso (`access_token`, tipo Bearer, 15"
            + " minutos) viaja en el cuerpo de la respuesta y el token de renovación llega solo en"
            + " la cookie `refresh_token` (HttpOnly, 7 días).")
public class AuthController {

  private static final String REFRESH_COOKIE_DESCRIPTION =
      "Token de renovación. Su ausencia produce el mismo 401 que un token inválido.";

  private final AuthenticationService authenticationService;
  private final UserMapper userMapper;
  private final RefreshCookieFactory refreshCookieFactory;
  private final RefreshTokenService refreshTokenService;

  public AuthController(
      AuthenticationService authenticationService,
      UserMapper userMapper,
      RefreshCookieFactory refreshCookieFactory,
      RefreshTokenService refreshTokenService) {
    this.authenticationService = authenticationService;
    this.userMapper = userMapper;
    this.refreshCookieFactory = refreshCookieFactory;
    this.refreshTokenService = refreshTokenService;
  }

  @SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
  @SecurityRequirement(name = "bearerAuth", scopes = "ADMIN")
  @Operation(
      summary = "Identidad actual",
      description =
          "Devuelve la cuenta a la que pertenece el token de acceso (id, correo, nombre y rol). La"
              + " usan los roles `CUSTOMER` y `ADMIN`, por ejemplo para comprobar que la sesión"
              + " sigue vigente. Solo lectura: no renueva ni extiende el token.",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Datos de la cuenta autenticada.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = UserResponse.class))),
        @ApiResponse(
            responseCode = "401",
            description = "Sin token, expirado o inválido (WWW-Authenticate: Bearer).",
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @GetMapping("/me")
  public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
    return authenticationService
        .me(CurrentUser.id(jwt))
        .map(userMapper::toResponse)
        .orElseThrow(CurrentUser::unauthorized);
  }

  @SecurityRequirements
  @Operation(
      summary = "Registrar un cliente (rol CUSTOMER)",
      description =
          "Operación pública que crea una cuenta nueva con rol `CUSTOMER`; no es posible elegir el"
              + " rol. El correo se compara sin distinguir mayúsculas y debe ser único. Crear la"
              + " cuenta no inicia sesión: después hay que llamar a `login`.",
      responses = {
        @ApiResponse(
            responseCode = "201",
            description = "Cuenta creada. No inicia sesión.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = UserResponse.class))),
        @ApiResponse(
            responseCode = "400",
            description =
                "Validación fallida (incluye enviar `role` o una contraseña fuera de política).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "409",
            description = "El correo ya está en uso (tipo email-already-in-use).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PostMapping("/register")
  public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
    User user =
        authenticationService.register(
            Objects.requireNonNull(request.email()),
            Objects.requireNonNull(request.displayName()),
            Objects.requireNonNull(request.password()));
    return ResponseEntity.status(HttpStatus.CREATED).body(userMapper.toResponse(user));
  }

  @SecurityRequirements
  @Operation(
      summary = "Iniciar sesión",
      description =
          "Operación pública para cuentas `CUSTOMER` y `ADMIN`. Devuelve un token de acceso Bearer "
              + "de corta duración y entrega el token de renovación solo en la cookie "
              + "refresh_token. Credenciales incorrectas, correo inexistente, cuenta bloqueada o "
              + "deshabilitada producen la misma respuesta, para no revelar qué cuentas existen. "
              + "Tras 5 intentos fallidos desde el mismo origen para un mismo correo se responde "
              + "429 con `Retry-After` (15 minutos), incluso con la contraseña correcta; ese límite "
              + "expira solo. Además, 20 fallos acumulados bloquean la cuenta temporalmente "
              + "(`temporarilyLocked` en la administración de usuarios) y siguen respondiendo como "
              + "credenciales inválidas.",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Sesión iniciada. El token de renovación llega en Set-Cookie.",
            headers =
                @Header(
                    name = HttpHeaders.SET_COOKIE,
                    description =
                        "refresh_token=<43 caracteres base64url>; Path=/api/v1/auth;"
                            + " Max-Age=604800; HttpOnly; Secure; SameSite=Strict",
                    schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = TokenResponse.class))),
        @ApiResponse(
            responseCode = "400",
            description = "Cuerpo inválido: `email` o `password` vacíos o ausentes.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = "Credenciales inválidas (tipo invalid-credentials).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PostMapping("/login")
  public ResponseEntity<TokenResponse> login(
      @Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest) {
    IssuedTokens tokens =
        authenticationService.login(
            Objects.requireNonNull(request.email()),
            Objects.requireNonNull(request.password()),
            servletRequest.getRemoteAddr());
    return ResponseEntity.ok()
        .header(
            HttpHeaders.SET_COOKIE, refreshCookieFactory.create(tokens.refreshToken()).toString())
        .body(new TokenResponse(tokens.accessToken(), "Bearer", tokens.expiresIn()));
  }

  @SecurityRequirements
  @Operation(
      summary = "Renovar la sesión (rotación del token de renovación)",
      description =
          "Operación pública que obtiene un nuevo token de acceso a partir de la cookie "
              + "refresh_token, sin volver a enviar la contraseña. Cada uso invalida el token "
              + "recibido y entrega uno nuevo en la misma familia. Reutilizar un token ya rotado "
              + "revoca toda la familia y obliga a iniciar sesión de nuevo, salvo que el reintento "
              + "llegue dentro de los 15 segundos siguientes a la rotación (peticiones "
              + "concurrentes del mismo cliente): en esa ventana de gracia no se considera "
              + "reutilización.",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Nuevo token de acceso; nueva cookie de renovación en Set-Cookie.",
            headers =
                @Header(
                    name = HttpHeaders.SET_COOKIE,
                    description =
                        "refresh_token=<43 caracteres base64url>; Path=/api/v1/auth;"
                            + " Max-Age=604800; HttpOnly; Secure; SameSite=Strict",
                    schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = TokenResponse.class))),
        @ApiResponse(
            responseCode = "401",
            description =
                "Token ausente, desconocido, expirado, reutilizado o usuario deshabilitado "
                    + "(tipo invalid-refresh-token).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "403",
            description = "Origen no permitido (CORS).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @PostMapping("/refresh")
  public ResponseEntity<TokenResponse> refresh(
      @Parameter(description = REFRESH_COOKIE_DESCRIPTION)
          @CookieValue(name = "refresh_token", required = false)
          @Nullable String refreshToken) {
    if (refreshToken == null) {
      throw new InvalidRefreshTokenException();
    }
    IssuedTokens tokens = refreshTokenService.rotate(refreshToken);
    return ResponseEntity.ok()
        .header(
            HttpHeaders.SET_COOKIE, refreshCookieFactory.create(tokens.refreshToken()).toString())
        .body(new TokenResponse(tokens.accessToken(), "Bearer", tokens.expiresIn()));
  }

  @SecurityRequirements
  @Operation(
      summary = "Cerrar sesión",
      description =
          "Operación pública e idempotente: responde 204 aunque la cookie esté ausente, sea "
              + "desconocida o haya expirado. Revoca toda la familia del token de renovación "
              + "recibido y borra la cookie (Max-Age=0). El token de acceso ya emitido sigue "
              + "siendo válido hasta que expire.",
      responses = {
        @ApiResponse(
            responseCode = "204",
            description = "Sesión cerrada (o no existía). La cookie se borra con Max-Age=0.",
            headers =
                @Header(
                    name = HttpHeaders.SET_COOKIE,
                    description = "Borrado de la cookie refresh_token (Max-Age=0).",
                    schema = @Schema(type = "string")))
      })
  @ApiResponse(
      responseCode = "403",
      description = "Origen no permitido (CORS).",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @PostMapping("/logout")
  public ResponseEntity<Void> logout(
      @Parameter(
              description = "Token de renovación. Su ausencia o invalidez también produce 204.")
          @CookieValue(name = "refresh_token", required = false)
          @Nullable String refreshToken) {
    refreshTokenService.revoke(refreshToken);
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, refreshCookieFactory.clear().toString())
        .build();
  }
}

package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.AddressService;
import com.mangateca.api.identity.domain.ShippingAddress;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Libreta de direcciones del usuario autenticado; la identidad sale solo del {@code sub} del token y
 * una direccion ajena responde igual que una inexistente (FR-013).
 */
@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "Addresses", description = "Libreta de direcciones de envío del usuario")
public class AddressController {

  private static final String ADDRESSES = "/api/v1/users/me/addresses/";
  private static final String UNAUTHORIZED =
      "Sin token, token inválido o usuario inexistente o deshabilitado (WWW-Authenticate: Bearer).";
  private static final String VALIDATION = "Validación fallida, con un elemento en `errors` por campo.";
  private static final String NOT_FOUND = "Dirección inexistente o de otro usuario (respuesta idéntica).";
  private static final String NOT_FOUND_EXAMPLE =
      "{\"type\":\"urn:mangateca:problem:address-not-found\",\"title\":\"Not Found\",\"status\":404,"
          + "\"detail\":\"Dirección no encontrada.\",\"instance\":\"/api/v1/users/me/addresses/0b7f…\"}";
  private static final String LIMIT_EXAMPLE =
      "{\"type\":\"urn:mangateca:problem:address-limit-reached\",\"title\":\"Conflict\",\"status\":409,"
          + "\"detail\":\"Se alcanzó el máximo de 10 direcciones.\",\"instance\":\"/api/v1/users/me/addresses\"}";

  private final AddressService addressService;
  private final AddressMapper addressMapper;

  public AddressController(AddressService addressService, AddressMapper addressMapper) {
    this.addressService = addressService;
    this.addressMapper = addressMapper;
  }

  @Operation(
      summary = "Listar direcciones propias",
      description = "Predeterminada primero; el resto de la más reciente a la más antigua.",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(responseCode = "200", description = "Página de direcciones."),
        @ApiResponse(
            responseCode = "400",
            description = VALIDATION,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = UNAUTHORIZED,
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
      })
  @GetMapping("/addresses")
  public PageResponse<AddressResponse> list(
      @AuthenticationPrincipal @Nullable Jwt jwt, @Valid @ModelAttribute PageParams pageParams) {
    return PageResponse.from(
        addressService
            .list(CurrentUser.id(jwt), pageParams.toPageRequest())
            .map(addressMapper::toResponse));
  }

  @Operation(
      summary = "Agregar una dirección",
      description = "La primera dirección queda predeterminada aunque `makeDefault` sea false.",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(
            responseCode = "201",
            description = "Dirección creada.",
            headers =
                @Header(
                    name = HttpHeaders.LOCATION,
                    schema =
                        @Schema(type = "string", example = "/api/v1/users/me/addresses/0b7f…")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = AddressResponse.class))),
        @ApiResponse(
            responseCode = "400",
            description = VALIDATION,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = UNAUTHORIZED,
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "409",
            description = "Límite de 10 direcciones alcanzado.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "limit", value = LIMIT_EXAMPLE)))
      })
  @PostMapping(value = "/addresses", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<AddressResponse> create(
      @AuthenticationPrincipal @Nullable Jwt jwt, @Valid @RequestBody AddressRequest request) {
    ShippingAddress created =
        addressService.create(CurrentUser.id(jwt), request.toDetails(), request.makeDefault());
    return ResponseEntity.created(URI.create(ADDRESSES + created.getId()))
        .body(addressMapper.toResponse(created));
  }

  @Operation(
      summary = "Consultar una dirección propia",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(responseCode = "200", description = "Dirección."),
        @ApiResponse(
            responseCode = "400",
            description = "addressId mal formado.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = UNAUTHORIZED,
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "404",
            description = NOT_FOUND,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "notFound", value = NOT_FOUND_EXAMPLE)))
      })
  @GetMapping("/addresses/{addressId}")
  public AddressResponse get(
      @AuthenticationPrincipal @Nullable Jwt jwt, @PathVariable UUID addressId) {
    return addressMapper.toResponse(addressService.get(CurrentUser.id(jwt), addressId));
  }

  @Operation(
      summary = "Editar una dirección propia (reemplazo completo)",
      description =
          "`makeDefault: true` la marca como predeterminada; false o ausente no desmarca la"
              + " predeterminada actual.",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(responseCode = "200", description = "Dirección actualizada."),
        @ApiResponse(
            responseCode = "400",
            description = VALIDATION,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = UNAUTHORIZED,
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "404",
            description = NOT_FOUND,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "notFound", value = NOT_FOUND_EXAMPLE)))
      })
  @PutMapping(value = "/addresses/{addressId}", consumes = MediaType.APPLICATION_JSON_VALUE)
  public AddressResponse update(
      @AuthenticationPrincipal @Nullable Jwt jwt,
      @PathVariable UUID addressId,
      @Valid @RequestBody AddressRequest request) {
    return addressMapper.toResponse(
        addressService.update(
            CurrentUser.id(jwt), addressId, request.toDetails(), request.makeDefault()));
  }

  @Operation(
      summary = "Eliminar una dirección propia",
      description = "Si era la predeterminada, la más reciente de las restantes pasa a serlo.",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(responseCode = "204", description = "Eliminada."),
        @ApiResponse(
            responseCode = "400",
            description = "addressId mal formado.",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = UNAUTHORIZED,
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "404",
            description = NOT_FOUND,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "notFound", value = NOT_FOUND_EXAMPLE)))
      })
  @DeleteMapping("/addresses/{addressId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@AuthenticationPrincipal @Nullable Jwt jwt, @PathVariable UUID addressId) {
    addressService.delete(CurrentUser.id(jwt), addressId);
  }

  @Operation(
      summary = "Marcar la dirección predeterminada",
      security = @SecurityRequirement(name = "bearerAuth"),
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Nueva predeterminada (idempotente si ya lo era).",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = AddressResponse.class))),
        @ApiResponse(
            responseCode = "400",
            description = VALIDATION,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "401",
            description = UNAUTHORIZED,
            headers =
                @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string")),
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
            responseCode = "404",
            description = NOT_FOUND,
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "notFound", value = NOT_FOUND_EXAMPLE)))
      })
  @PutMapping(value = "/default-address", consumes = MediaType.APPLICATION_JSON_VALUE)
  public AddressResponse makeDefault(
      @AuthenticationPrincipal @Nullable Jwt jwt, @Valid @RequestBody DefaultAddressRequest request) {
    return addressMapper.toResponse(
        addressService.makeDefault(CurrentUser.id(jwt), Objects.requireNonNull(request.addressId())));
  }
}

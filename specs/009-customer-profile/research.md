# Research: Customer Profile

**Feature**: 009-customer-profile | **Date**: 2026-11-11 | **Constitución**: v5.0.0

Cada decisión resuelve una incógnita del Technical Context de [plan.md](plan.md). No quedan
«NEEDS CLARIFICATION».

## R1. Módulo: ampliar `identity`, no crear un módulo nuevo

- **Decision**: datos personales, direcciones y cambio de contraseña viven en el módulo `identity`
  existente (`identity/{domain,application,web}`).
- **Rationale**: el cambio de contraseña y la edición del nombre mutan la entidad `User` y revocan
  `RefreshToken`, que son internos de `identity` (Constitución I prohíbe tocarlos desde otro módulo).
  Las direcciones necesitan además (a) rechazar al usuario deshabilitado (Edge Cases) y (b) un
  candado por usuario para el límite de 10 y la predeterminada única (R5); ambas cosas las da la
  fila `users`, que solo `identity` puede leer y bloquear.
- **Alternatives considered**: módulo `customer`/`profile` para las direcciones. Exigiría una
  fachada pública nueva en `identity` (`isEnabled(userId)` + candado) o una tabla «dueño» propia solo
  para serializar; más indirección sin beneficio hoy. Si el checkout futuro usa la libreta, `identity`
  expondrá entonces una fachada de lectura (fuera de alcance, VII YAGNI).

## R2. Rutas

- **Decision**:

  | Operación | Método y ruta | Éxito |
  |-----------|---------------|-------|
  | Consultar perfil | `GET /api/v1/users/me` | 200 |
  | Actualizar datos personales | `PATCH /api/v1/users/me` | 200 |
  | Listar direcciones | `GET /api/v1/users/me/addresses?page&size` | 200 |
  | Crear dirección | `POST /api/v1/users/me/addresses` | 201 + `Location` |
  | Consultar dirección | `GET /api/v1/users/me/addresses/{addressId}` | 200 |
  | Editar dirección | `PUT /api/v1/users/me/addresses/{addressId}` | 200 |
  | Eliminar dirección | `DELETE /api/v1/users/me/addresses/{addressId}` | 204 |
  | Marcar predeterminada | `PUT /api/v1/users/me/default-address` | 200 |
  | Cambiar contraseña | `PUT /api/v1/users/me/password` | 204 |

- **Rationale**: `users` y `addresses` son colecciones en plural; `me` es el identificador del
  recurso resuelto desde el token (nunca un UUID del cliente, Constitución V). `default-address` y
  `password` son sub-recursos singulares que representan una propiedad única del usuario y se
  manipulan con `PUT` (excepción admitida por IV en la v5.0.0); ninguno es un verbo. `GET
  /api/v1/auth/me` (002) no cambia.
- **Alternatives considered**: `/api/v1/profile` (singular, no es colección ni sub-recurso: viola IV);
  `/api/v1/auth/change-password` (la excepción de verbos es solo para la entrada de autenticación);
  `POST .../addresses/{id}/default` (acción como sub-recurso, prohibido por IV).

## R3. Actualización parcial del perfil (`PATCH`)

- **Decision**: `PATCH` con `application/json` y un record `UpdateProfileRequest(displayName, phone,
  email, role, enabled)`. Semántica (Clarifications):
  - `displayName` ausente o `null` → se conserva; presente → recortado, 1–100 o 400.
  - `phone` ausente o `null` → se conserva; `""` o solo espacios → se elimina; otro valor → se
    normaliza (R4) o 400.
  - `email`, `role`, `enabled` existen solo para rechazarse con `@Null` (FR-004), igual que `role` en
    `RegisterRequest` (002). Cualquier valor no nulo → 400 por campo, sin aplicar nada.
  - Sin cambios efectivos → 200 con el perfil igual.
- **Rationale**: un record con `@Nullable` no distingue «ausente» de `null`; tratar ambos como
  «conservar» y reservar `""` para borrar el teléfono cumple la clarificación sin JSON Merge Patch.
- **Alternatives considered**: `application/merge-patch+json` con `JsonNode` (validación manual, sin
  Bean Validation por campo); `PUT` completo (contradice la clarificación de actualización parcial).

## R4. Teléfono y región como valores validados

- **Decision**:
  - VO `PhoneNumber` (`identity.domain`, record): normaliza quitando espacios, `-`, `.`, `(` y `)`;
    el resultado MUST cumplir `^\+[0-9]{8,15}$` (FR-003). En la web, `@ValidPhone` delega en
    `PhoneNumber.isValid` (mismo patrón que `@ValidPassword` de la 002); en BD, columna
    `VARCHAR(16)` con `CHECK`.
  - Enum `ChileanRegion` con las 16 regiones y su código ISO 3166-2:CL sin prefijo (`AP`, `TA`, `AN`,
    `AT`, `CO`, `VS`, `RM`, `LI`, `ML`, `NB`, `BI`, `AR`, `LR`, `LL`, `AI`, `MA`). El DTO recibe
    `String` con `@Pattern(regexp = ChileanRegion.CODES)` para que un valor inválido produzca un error
    por campo `region` (FR-021); un test unitario garantiza que `CODES` coincide con las constantes.
- **Rationale**: un enum en el DTO fallaría en la deserialización (400 sin campo). El código corto es
  estable y el frontend muestra el nombre.
- **Alternatives considered**: tabla de regiones (catálogo estático, YAGNI); restricción
  `@ValidRegion` propia (un validador más para lo que hace `@Pattern`).

## R5. Concurrencia: candado sobre la fila del usuario

- **Decision**: toda operación que muta perfil, direcciones o contraseña comienza con
  `UserRepository.findByIdForUpdate(userId)` (`PESSIMISTIC_WRITE`, nuevo). Con la fila bloqueada se
  cargan las direcciones del usuario (≤ 10), se aplica la regla y se confirma.
- **Rationale**:
  - Límite de 10 ante altas simultáneas (FR-008) y predeterminada única ante marcas simultáneas
    (FR-009, FR-010): las operaciones del mismo usuario se serializan; usuarios distintos no compiten.
  - Pérdida de actualización: Hibernate actualiza todas las columnas de `User`. Sin candado, un
    `PATCH` del perfil concurrente con un inicio de sesión fallido podría reescribir
    `failed_login_attempts` con el valor viejo y desarmar el bloqueo (002 FR-010). El login ya bloquea
    la fila (`findByEmailForUpdate`), así que ambos caminos se serializan.
  - «Gana la última confirmada» (Assumptions) se cumple sin versión optimista.
- **Alternatives considered**: `@Version` (convierte la carrera en 409, que la spec no pide);
  `pg_advisory_xact_lock` (SQL nativo y otra fuente de verdad); `SERIALIZABLE` (reintentos).

## R6. Predeterminada única: regla en el dominio + restricción diferida en BD

- **Decision**:
  - Clase de dominio `AddressBook` (no JPA) construida con las direcciones del usuario: `add`,
    `update`, `remove`, `makeDefault`. Aplica FR-008, FR-009, FR-010 y FR-011 y es la única que cambia
    `ShippingAddress.isDefault`.
  - Respaldo en BD: `EXCLUDE USING btree (user_id WITH =) WHERE (is_default) DEFERRABLE INITIALLY
    DEFERRED`.
- **Rationale**: las invariantes abarcan el conjunto de direcciones, no una fila; deben vivir en el
  dominio (II). La restricción es diferida porque Hibernate no garantiza que la fila vieja se
  actualice a `false` antes de que la nueva pase a `true` dentro del mismo flush; un índice único
  parcial (no diferible en PostgreSQL) fallaría según el orden. Comprobada al confirmar, solo actúa si
  el dominio o el candado fallan.
- **Alternatives considered**: índice único parcial + `flush` manual en orden (frágil); `UPDATE`
  masivo para limpiar la predeterminada (deja entidades obsoletas en el contexto de persistencia);
  `default_address_id` en `users` (FK circular y `users` cambiaría en cada marca).
- **Verificación pendiente en tasks**: un IT de migración que inserte dos predeterminadas del mismo
  usuario y confirme el rechazo al hacer commit.

## R7. Orden y «más reciente»

- **Decision**: listado `ORDER BY is_default DESC, created_at DESC, id DESC`; al eliminar la
  predeterminada, la nueva es la de mayor `(created_at, id)` entre las restantes (FR-011). «Reciente»
  = fecha de creación, no de última edición.
- **Rationale**: criterio estable y determinista; `id` desempata altas en el mismo instante.
- **Alternatives considered**: `updated_at` (editar una dirección cambiaría cuál hereda la marca).

## R8. Cambio de contraseña

- **Decision**: `PasswordChangeService.change(userId, current, next)`, `@Transactional(noRollbackFor =
  InvalidCurrentPasswordException.class)`, en este orden:
  1. Bloquea la fila (R5); usuario ausente o deshabilitado → 401.
  2. Cuenta bloqueada → 429 `account-locked` con `Retry-After` (segundos hasta `lockedUntil`), sin
     evaluar la contraseña (Edge Cases).
  3. `matches(current, hash)` falso → `User.registerFailedLogin` (mismo contador y reglas que el
     login, FR-016) y 400 `invalid-current-password`; el `noRollbackFor` confirma el contador.
  4. `next.equals(current)` → 400 por campo `newPassword` (FR-017). Se compara tras verificar
     `current`, así que no exige un segundo bcrypt.
  5. `User.changePassword(encode(next), now)`: nuevo hash y contador a cero.
  6. `RefreshTokenRepository.revokeAllByUser(userId, now)` (nuevo `@Modifying`): revoca todas las
     familias, incluida la de la sesión actual (FR-018).
  7. Publica `PasswordChanged(userId, occurredAt)` (R10). Respuesta 204.
  La política (8–64, ≤ 72 bytes) se valida con `@ValidPassword` en el DTO y otra vez en el servicio
  con `PasswordPolicy` (defensa en profundidad, como el registro).
- **Rationale**: un 401 para la contraseña actual incorrecta haría que el frontend intente renovar la
  sesión o la cierre; 400 con tipo propio lo distingue. 429 con `Retry-After` le dice al dueño cuándo
  reintentar (no hay enumeración: ya está autenticado). La cookie de renovación no se borra: el token
  queda revocado y la próxima renovación responde 401.
- **Alternatives considered**: 403 para la contraseña incorrecta (semántica de permisos); 423 Locked
  (WebDAV, poco soportado por clientes); revocar todo salvo la familia actual (descartado en
  Clarifications).

## R9. Identidad, roles y usuario deshabilitado

- **Decision**: `CurrentUser.id(Jwt)` package-private en `identity.web` (extraído del helper privado
  de `AuthController`, que pasa a usarlo sin cambiar su contrato). Los tres servicios llevan
  `@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")` y la cadena de filtros gana
  `.requestMatchers("/api/v1/users/**").hasAnyRole("CUSTOMER", "ADMIN")`. Cada operación carga el
  usuario y, si no existe o está deshabilitado, responde 401 igual que `GET /api/v1/auth/me`.
- **Rationale**: deny-by-default explícito más refuerzo por método (V); la identidad sale solo del
  `sub` (FR-013).
- **Alternatives considered**: dejar `/api/v1/users/**` en `anyRequest().authenticated()` (correcto
  hoy, pero un rol futuro quedaría admitido sin decisión).

## R10. Evento `PasswordChanged`

- **Decision**: record público `com.mangateca.api.identity.PasswordChanged(UUID userId, Instant
  occurredAt)` publicado con `ApplicationEventPublisher` dentro de la transacción, igual que
  `UserRegistered`. Sin correo, nombre ni hashes (FR-022). Ningún listener en esta feature.
- **Rationale**: misma vía de eventos que ya usa el módulo (`spring-modulith-starter-jdbc`).
- **Alternatives considered**: ninguno; la spec pide el evento.

## R11. Errores (`ProblemDetail`)

- **Decision**: excepciones `ErrorResponseException` con tipo y detalle constantes, como
  `CartFullException`; el `GlobalExceptionHandler` no cambia.

  | Tipo (`urn:mangateca:problem:`) | Estado | Cuándo |
  |---------------------------------|--------|--------|
  | (validación existente) | 400 | Bean Validation con `errors[].field` |
  | `invalid-current-password` | 400 | Contraseña actual incorrecta |
  | `same-password` | 400 | Nueva igual a la actual (con `errors[].field = newPassword`) |
  | `account-locked` | 429 | Cuenta bloqueada al cambiar la contraseña |
  | `address-not-found` | 404 | Dirección inexistente **o ajena** (mismo cuerpo, FR-013) |
  | `address-limit-reached` | 409 | Ya hay 10 direcciones |

- **Rationale**: el detalle constante nunca incluye datos del usuario (FR-019, Higiene).
- **Alternatives considered**: `same-password` como validación de clase en el DTO (necesitaría
  comparar en claro en la capa web; mejor en el servicio, junto a la verificación).

## R12. Paginación

- **Decision**: `PageParams` (20 por defecto, máximo 100) y `PageResponse` propios de `identity.web`,
  copiando los de `order.web` (cada módulo tiene los suyos; no son API pública compartida).
- **Rationale**: Constitución IV exige paginar todo listado aunque el máximo sea 10; mantener la
  convención existente evita una dependencia entre módulos.
- **Alternatives considered**: mover `PageParams` a `platform` (refactor de 3 módulos fuera de
  alcance).

## R13. Tests (Constitución VI)

- **Decision**:
  1. Arquitectura: `ModularityTests` existente (sin cambios de `allowedDependencies`).
  2. Dominio sin Spring: `PhoneNumberTests`, `AddressDetailsTests`, `AddressBookTests` (límite,
     primera = predeterminada, cambio, herencia al borrar, vacío), `UserProfileTests`
     (`updateProfile`, `changePassword` reinicia el contador), `ChileanRegionTests` (`CODES`).
  3. Seguridad: 401 anónimo y con usuario deshabilitado en las 9 operaciones; IDOR A↔B → 404 sin
     cambios en GET/PUT/DELETE/default; contraseña ausente de respuestas y logs (SC-006).
  4. Flujo feliz: `ProfileIT`, `AddressBookIT`, `PasswordChangeIT` (login solo con la nueva, refresh
     viejo → 401, bloqueo tras 5 fallos, evento publicado).
  Además, `AddressConcurrencyIT` porque la spec lo exige (SC-004): 2 altas con 9 direcciones y 2
  marcas simultáneas. `FlywayMigrationIT` se amplía con la tabla nueva y la restricción diferida.
- **Rationale**: cubre lo obligatorio y lo que la spec pide explícitamente; sin tests de mappers ni
  DTO triviales.

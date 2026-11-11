# Research: User Administration

**Feature**: `010-user-administration` | **Fecha**: 2026-11-11 | **Constitución**: v5.0.0

Cada decisión sigue el formato Decisión / Razón / Alternativas. No quedan «NEEDS CLARIFICATION».

## R1. Módulo

- **Decisión**: todo en el módulo `identity` (dueño de `User`, `RefreshToken`, el `JwtDecoder` y el
  emisor de tokens). Sin módulos nuevos ni cambios en otros módulos.
- **Razón**: bloqueo, rol, sesiones y validación de tokens son estado interno de `identity`; otro
  módulo necesitaría tipos internos (I).
- **Alternativas**: módulo `admin` transversal → requeriría exponer `User` y `RefreshTokenRepository`
  o una fachada nueva sin segundo consumidor.

## R2. Rutas

- **Decisión**:
  - `GET /api/v1/admin/users` (listado con filtros `role`, `status`, `q` y paginación).
  - `GET /api/v1/admin/users/{userId}` (detalle).
  - `PUT /api/v1/admin/users/{userId}/status` con `{"status": "BLOCKED" | "ENABLED"}`.
  - `PUT /api/v1/admin/users/{userId}/role` con `{"role": "CUSTOMER" | "ADMIN"}`.
  Los `PUT` responden `200` con el detalle actualizado.
- **Razón**: Constitución IV permite `/api/v1/admin/` + colección plural y sub-recursos singulares que
  son una propiedad única (`status`, `role`) manipulados con `PUT`; mismo patrón que
  `PUT /api/v1/admin/orders/{id}/status`. `PUT` es idempotente, coherente con FR-010 y FR-012.
- **Alternativas**: `POST .../block` y `.../unblock` → acciones como sub-recurso, prohibidas (IV);
  `PATCH /admin/users/{id}` con ambos campos → mezcla dos operaciones con efectos distintos.

## R3. Invalidación inmediata de tokens de acceso (FR-016)

- **Decisión**: columna `users.token_version INTEGER NOT NULL DEFAULT 0` y claim `token_version` en
  el JWT de acceso. Bloquear y cambiar de rol (efectivos) incrementan la versión. Un
  `OAuth2TokenValidator<Jwt>` (`AccessTokenStateValidator`) se encadena con el validador por defecto
  del `JwtDecoder` y rechaza el token si el usuario del `sub` existe y está deshabilitado o su versión
  difiere de la del token. Claim ausente = versión `0`.
- **Razón**: mecanismo nativo de Spring Security (V: sin filtros manuales ni librerías); comparación
  exacta, sin la ambigüedad de la precisión de segundos de `iat` (un token emitido en el mismo segundo
  que el bloqueo, tras volver a iniciar sesión, sería rechazado con un umbral temporal). Claim ausente
  = `0` mantiene válidos los tokens emitidos antes del despliegue y los `TestTokens` existentes de
  002–009 mientras la cuenta no se gestione. El fallo de validación produce el `401 invalid_token`
  existente del resource server.
- **Sujeto inexistente o no UUID**: el validador lo deja pasar; el comportamiento previo no cambia
  (las cuentas nunca se eliminan y los endpoints ya responden `401` para un `sub` desconocido). Evita
  romper los tests de 004–008 que acuñan tokens con sujetos arbitrarios.
- **Cableado**: `AccessTokenStateValidator` es un `@Component` de `identity.application`;
  `JwtKeyConfiguration.jwtDecoder` lo recibe como `ObjectProvider<AccessTokenStateValidator>` y lo
  encadena solo si está disponible. Los 14 `@WebMvcTest` que importan `JwtKeyConfiguration` no
  cargan repositorios (y usan `jwt()`, que no pasa por el decoder): con una dependencia obligatoria
  dejarían de arrancar.
- **Costo**: 1 consulta por clave primaria con proyección `(enabled, tokenVersion)` por petición
  autenticada. Sin caché (YAGNI; el volumen actual no lo justifica).
- **Cambio de contraseña (009)**: no incrementa la versión (Assumptions de la spec).
- **Alternativas**:
  - Umbral temporal `tokens_valid_after` vs `iat` → ambigüedad de precisión descrita.
  - Lista negra de `jti` → requiere `jti` y una tabla con caducidad para un caso que la versión cubre.
  - Acortar el TTL del token → no cumple «de inmediato».
  - Filtro servlet propio → prohibido (V).

## R4. Salvaguarda del último administrador bajo concurrencia (FR-015)

- **Decisión**: en `changeStatus` y `changeRole`, dentro de la transacción y en este orden:
  1. Si `actorId == userId` → `409 self-administration` sin tocar la BD (FR-014).
  2. `findEnabledAdminsForUpdate()`: `SELECT ... WHERE role = 'ADMIN' AND enabled ORDER BY id FOR
     UPDATE` (JPQL con `@Lock(PESSIMISTIC_WRITE)`).
  3. Si el actor no está en ese conjunto → `403` (fue bloqueado o degradado por otra transacción ya
     confirmada).
  4. `findByIdForUpdate(userId)` → `404` si no existe.
  5. Si la operación deja la cuenta sin capacidad de administrador habilitado (bloquear un `ADMIN`
     habilitado o degradarlo) y el conjunto tiene tamaño 1 → `409 last-admin`.
- **Razón**: dos administradores que se bloquean a la vez toman el mismo conjunto de filas en el
  mismo orden (`id`), así que se serializan; el segundo, al despertar, ve el conjunto ya sin el
  bloqueado (PostgreSQL reevalúa el `WHERE` de las filas actualizadas) y cae en el paso 3 o en el 5.
  Mantiene el orden usuario → token de la 009: la revocación de sesiones ocurre después de los
  candados de usuario.
- **Respuesta del perdedor**: si su petición se valida después de confirmarse el bloqueo, el
  `JwtDecoder` la rechaza con `401` (R3); si ya estaba validada, espera el candado y cae en el paso 3
  (`403`). El paso 5 (`409 last-admin`) es defensa en profundidad del invariante; FR-015 de la spec
  admite las tres respuestas.
- **Interbloqueos**: login, rotación y cambio de contraseña bloquean una sola fila de usuario y no
  esperan otra; no forman ciclos con este orden.
- **Alternativas**: `pg_advisory_xact_lock` → SQL nativo con retorno `void` incómodo en Spring Data;
  `@Version` → `409` genéricos que la spec no pide; restricción en BD → «al menos uno» no es
  expresable con `CHECK`.

## R5. Semántica de bloqueo y desbloqueo

- **Decisión**:
  - **Bloquear** (`status = BLOCKED`) una cuenta habilitada: `enabled = false`, `token_version + 1`,
    `revokeAllByUser`, evento `UserStatusChanged(ENABLED → BLOCKED)`. Ya bloqueada → `200` sin
    cambios ni evento.
  - **Desbloquear** (`status = ENABLED`) una cuenta bloqueada: `enabled = true`, contador de fallos a
    `0`, `locked_until = null`, evento `UserStatusChanged(BLOCKED → ENABLED)`. No toca la versión: la
    cuenta no tiene tokens válidos (se invalidaron al bloquear) y debe volver a iniciar sesión.
  - **Desbloquear una cuenta habilitada con bloqueo temporal o fallos acumulados** (escenario 4 de
    US2): reinicia contador y bloqueo temporal sin evento; si no hay nada que reiniciar, sin cambios.
- **Razón**: FR-009 exige reiniciar el bloqueo temporal al desbloquear; FR-010 y FR-020 hablan del
  estado administrativo (habilitada/bloqueada), que en este caso no cambia, así que no hay evento.
- **Alternativas**: un estado `TEMPORARILY_LOCKED` en el `PUT` → mezcla el bloqueo automático de la
  002 con el administrativo (Assumptions).

## R6. Cambio de rol

- **Decisión**: rol distinto del actual → asignar, `token_version + 1`, `revokeAllByUser`, evento
  `UserRoleChanged(previous, current)`; mismo rol → `200` sin cambios, sesiones conservadas. No toca
  `enabled` (FR-013).
- **Razón**: FR-011–FR-013, FR-016. El nuevo rol entra en el siguiente token emitido por login.

## R7. Listado, filtros y búsqueda

- **Decisión**: `JpaSpecificationExecutor<User>` con `UserSpecifications.of(role, enabled, q)`,
  mismo patrón que `OrderSpecifications`/`ProductSpecifications`. Orden `createdAt DESC, id DESC`.
  - `role`: `CUSTOMER` | `ADMIN`; `status`: `ENABLED` | `BLOCKED` (enlazados como enum; valor
    desconocido → `400` con su campo, como `status` en `/admin/orders`).
  - `q`: recortado; vacío no filtra; > 100 caracteres → `400` en `q`; `lower(email) LIKE` o
    `lower(display_name) LIKE '%q%'` con `%`, `_` y `\` escapados.
- **Acentos**: no se normalizan. El escenario 4 de US1 («PEREZ» encuentra «Ana Pérez») se cumple por
  el correo `ana.perez@mail.cl`; insensibilidad a acentos requeriría `unaccent` (extensión) sin
  requisito explícito (VII).
- **Índices**: ninguno nuevo; el volumen de cuentas no lo justifica.
- **Alternativas**: JPQL con parámetros opcionales `(:role is null or ...)` → tipado de `null`
  frágil en Hibernate 7 + PostgreSQL; búsqueda de texto completo → excesiva.

## R8. Paginación

- **Decisión**: record nuevo `AdminUserPageParams` en `identity.web`: `page` por defecto `0`
  (`< 0` o `> 1 000 000` → `400`), `size` por defecto `20`, `< 1` → `400`, **`> 100` se recorta a
  `100`**.
- **Razón**: el escenario 5 de US1 exige «recibe como mucho el máximo permitido»; el `PageParams`
  existente de `identity.web` rechaza con `400` y lo usa el listado de direcciones de la 009, cuyo
  contrato no debe cambiar.
- **Alternativas**: reutilizar `PageParams` → contradice el escenario 5; cambiar `PageParams` →
  rompe el contrato de la 009.

## R9. Respuestas

- **Decisión**: `AdminUserResponse` (listado) con `id`, `email`, `displayName`, `role`, `status`
  (`ENABLED` | `BLOCKED`), `temporarilyLocked` (`locked_until > now` con el `Clock` inyectado) y
  `createdAt`; `AdminUserDetailResponse` agrega `updatedAt`. Sin teléfono, hash, contador, tokens ni
  sesiones (FR-004, FR-005).
- **Razón**: minimización de PII; el teléfono no figura en FR-004.

## R10. Cuerpos de entrada y campos no permitidos

- **Decisión**: `AdminUserStatusRequest(status, email, password, role, enabled)` y
  `AdminUserRoleRequest(role, email, password, status, enabled)`; el campo operativo es `String` con
  `@NotNull` + `@Pattern` (valor desconocido → `400` en su campo, convención de la 007 R9); los demás
  existen solo para rechazarse con `@Null`. Campos desconocidos no listados se ignoran (configuración
  global de Jackson), igual que en la 009.
- **Razón**: Edge Case «campos adicionales no permitidos (por ejemplo correo o contraseña)» con el
  mismo mecanismo que `UpdateProfileRequest`.
- **Alternativas**: `FAIL_ON_UNKNOWN_PROPERTIES` global → cambia contratos de 002–009.

## R11. Errores

- **Decisión**: excepciones `ErrorResponseException` con tipo constante y detalle fijo, sin cambios
  en `GlobalExceptionHandler`:
  - `404 urn:mangateca:problem:user-not-found` (`ManagedUserNotFoundException`; la
    `UserNotFoundException` existente es el `401` de `me` y no se reutiliza).
  - `409 urn:mangateca:problem:self-administration` (FR-014).
  - `409 urn:mangateca:problem:last-admin` (FR-015).
  - `403` sin tipo propio cuando el actor dejó de ser administrador habilitado (R4, paso 3).
  - `userId` mal formado → `400` existente.

## R12. Eventos de dominio (FR-020)

- **Decisión**: records públicos en el paquete raíz `identity`:
  `UserStatusChanged(userId, changedBy, previous, current, occurredAt)` con el enum público
  `AccountStatus { ENABLED, BLOCKED }`, y `UserRoleChanged(userId, changedBy, previous, current,
  occurredAt)`. Publicados con `ApplicationEventPublisher` solo en cambios efectivos. Sin correo ni
  nombre.
- **Razón**: «valor anterior y nuevo» literal de FR-020; dos eventos porque representan hechos
  distintos («cuenta bloqueada/desbloqueada», «rol cambiado») y ningún consumidor los necesita juntos.
- **Alternativas**: tres eventos (`UserBlocked`, `UserUnblocked`, `UserRoleChanged`) → el
  anterior/nuevo de estado sería implícito; un evento genérico con `Object` → sin tipado.

## R13. Seguridad

- **Decisión**: `/api/v1/admin/**` ya exige `ROLE_ADMIN` en `SecurityConfiguration`; además
  `@PreAuthorize("hasRole('ADMIN')")` en `UserAdministrationService`. El actor se toma del `sub` del
  token (`CurrentUser.id`), nunca de la petición (FR-018).
- **Logs**: solo identificadores (`userId`, `changedBy`); nunca correo, nombre ni tokens (SC-006).

## R14. Tests obligatorios (VI)

- **Decisión**:
  1. `ModularityTests` (existente) sigue pasando.
  2. Unitarios de `User`: `block`, `unblock`, `changeRole` (idempotencia, versión, reinicios).
  3. Seguridad (IT): `403` para `CUSTOMER`, `401` sin token; token previo al bloqueo y al cambio de
     rol rechazado (`401`) en un recurso protegido; login y refresh rechazados tras bloquear.
  4. Flujo feliz (IT): listar con filtros y búsqueda, bloquear/desbloquear, promover/degradar.
  5. Concurrencia (IT): dos administradores únicos se bloquean a la vez → queda exactamente uno
     habilitado y una respuesta `409` o `403`.
  `@WebMvcTest` del controlador para validación de filtros y cuerpos (opcional, MAY).
